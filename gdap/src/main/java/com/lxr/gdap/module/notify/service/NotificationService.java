package com.lxr.gdap.module.notify.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.PageParamUtils;
import com.lxr.gdap.module.notify.dto.NotificationEventMessage;
import com.lxr.gdap.module.notify.entity.Notification;
import com.lxr.gdap.module.notify.mapper.NotificationMapper;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * In-app notification service dispatching events through Redis Stream with idempotent persistence and SSE push.
 */
@Slf4j
@Service
public class NotificationService {

    private static final Set<String> CONTRACT_BIZ_TYPES = Set.of(
            ContractWorkflowConstants.NOTIFY_BIZ_SIGN_TASK,
            ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
            ContractWorkflowConstants.NOTIFY_BIZ_SEAL_PENDING,
            ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_SIGNED,
            ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN,
            ContractWorkflowConstants.NOTIFY_BIZ_TEMPLATE_PUBLISHED
    );
    private static final Set<String> ORG_APPLY_BIZ_TYPES = Set.of(
            ContractWorkflowConstants.NOTIFY_BIZ_ORG_JOIN_REQUEST
    );
    private static final Set<String> MEMBER_CHANGE_BIZ_TYPES = Set.of(
            ContractWorkflowConstants.NOTIFY_BIZ_MEMBER_CHANGE
    );

    private final NotificationMapper notificationMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SseNotificationHub sseNotificationHub;
    private final NotificationStreamPublisher streamPublisher;

    /**
     * Construct notification service with persistence mapper, org lookup, SSE hub, and stream publisher.
     */
    public NotificationService(
            NotificationMapper notificationMapper,
            SysOrganizationMapper organizationMapper,
            SseNotificationHub sseNotificationHub,
            NotificationStreamPublisher streamPublisher
    ) {
        this.notificationMapper = notificationMapper;
        this.organizationMapper = organizationMapper;
        this.sseNotificationHub = sseNotificationHub;
        this.streamPublisher    = streamPublisher;
    }

    /**
     * Send an asynchronous notification resolving organization name and default target route automatically.
     */
    @Async(CommonConstants.ASYNC_EXECUTOR_NAME)
    public void sendAsync(
            Long userId,
            Long orgId,
            String bizType,
            Long bizId,
            String title,
            String content
    ) {
        dispatchNotification(userId, orgId, null, bizType, bizId, null, title, content);
    }

    /**
     * Send an asynchronous notification with explicit organization name and frontend target route.
     */
    @Async(CommonConstants.ASYNC_EXECUTOR_NAME)
    public void sendAsync(
            Long userId,
            Long orgId,
            String orgName,
            String bizType,
            Long bizId,
            String targetPath,
            String title,
            String content
    ) {
        dispatchNotification(userId, orgId, orgName, bizType, bizId, targetPath, title, content);
    }

    /**
     * Persist a notification event idempotently by eventId and push via SSE solely for newly inserted rows.
     */
    public boolean persistIdempotent(NotificationEventMessage message) {
        if (message == null || message.getUserId() == null) {
            return false;
        }

        String eventId = StringUtils.hasText(message.getEventId())
                ? message.getEventId().trim()
                : generateEventId();

        Notification notification = new Notification();
        notification.setEventId(eventId);
        notification.setOrgId(message.getOrgId());
        notification.setOrgName(message.getOrgName());
        notification.setUserId(message.getUserId());
        notification.setBizType(message.getBizType());
        notification.setBizId(message.getBizId());
        notification.setTargetPath(message.getTargetPath());
        notification.setTitle(message.getTitle());
        notification.setContent(message.getContent());
        notification.setReadStatus(CommonConstants.READ_STATUS_UNREAD);
        notification.setCreatedAt(message.getCreatedAt() != null ? message.getCreatedAt() : LocalDateTime.now());

        // Rely on partial unique index uk_notification_event_id to prevent duplicate inserts and SSE pushes
        try {
            notificationMapper.insert(notification);
        } catch (DuplicateKeyException ex) {
            log.debug("Ignoring duplicate notification eventId={}", eventId);
            return false;
        }

        // Emit real-time SSE event only after database insertion succeeds
        sseNotificationHub.push(notification.getUserId(), notification);
        return true;
    }

    /**
     * Paginate notifications owned by a specific user with optional organization and read-status filters.
     */
    public PageResult<Notification> listUserNotifications(
            Long userId,
            Long orgId,
            Integer readStatus,
            long pageNum,
            long pageSize
    ) {
        return listUserNotifications(userId, orgId, readStatus, null, pageNum, pageSize);
    }

    /**
     * Paginate notifications owned by a user with optional organization, read-status, and category filters.
     */
    public PageResult<Notification> listUserNotifications(
            Long userId,
            Long orgId,
            Integer readStatus,
            String category,
            long pageNum,
            long pageSize
    ) {
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getCreatedAt);
        if (orgId != null) {
            wrapper.eq(Notification::getOrgId, orgId);
        }
        if (readStatus != null) {
            wrapper.eq(Notification::getReadStatus, readStatus);
        }

        // Map inbox category alias to concrete biz_type values
        Set<String> categoryBizTypes = resolveBizTypesByCategory(category);
        if (categoryBizTypes != null) {
            if (categoryBizTypes.isEmpty()) {
                return PageResult.of(PageParamUtils.buildPage(pageNum, pageSize));
            }
            wrapper.in(Notification::getBizType, categoryBizTypes);
        }

        Page<Notification> page = notificationMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        return PageResult.of(page);
    }

    /**
     * Map an inbox filter category code to its corresponding notification biz_type set.
     */
    private Set<String> resolveBizTypesByCategory(String category) {
        if (!StringUtils.hasText(category)) {
            return null;
        }
        String normalized = category.trim().toUpperCase(Locale.ROOT);
        if ("CONTRACT".equals(normalized)) {
            return CONTRACT_BIZ_TYPES;
        }
        if ("ORG_APPLY".equals(normalized)) {
            return ORG_APPLY_BIZ_TYPES;
        }
        if ("MEMBER_CHANGE".equals(normalized)) {
            return MEMBER_CHANGE_BIZ_TYPES;
        }
        return Set.of();
    }

    /**
     * Count unread notifications for a user optionally filtered by organization ID.
     */
    public long countUnread(Long userId, Long orgId) {
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadStatus, CommonConstants.READ_STATUS_UNREAD);
        if (orgId != null) {
            wrapper.eq(Notification::getOrgId, orgId);
        }

        Long count = notificationMapper.selectCount(wrapper);
        return count == null ? 0L : count;
    }

    /**
     * Mark a single notification as read strictly by its owning user.
     */
    @Transactional(rollbackFor = Exception.class)
    public void markAsRead(Long notificationId, Long userId) {
        Notification notification = notificationMapper.selectById(notificationId);
        if (notification == null || !Objects.equals(userId, notification.getUserId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Notification not found");
        }
        if (Objects.equals(CommonConstants.READ_STATUS_READ, notification.getReadStatus())) {
            return;
        }

        notification.setReadStatus(CommonConstants.READ_STATUS_READ);
        notification.setReadAt(LocalDateTime.now());
        notificationMapper.updateById(notification);
    }

    /**
     * Mark all unread notifications owned by a user as read (optionally scoped to one organization).
     */
    @Transactional(rollbackFor = Exception.class)
    public void markAllAsRead(Long userId, Long orgId) {
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadStatus, CommonConstants.READ_STATUS_UNREAD);
        if (orgId != null) {
            wrapper.eq(Notification::getOrgId, orgId);
        }

        // Update matching unread notifications in place
        Notification patch = new Notification();
        patch.setReadStatus(CommonConstants.READ_STATUS_READ);
        patch.setReadAt(LocalDateTime.now());
        notificationMapper.update(patch, wrapper);
    }

    /**
     * Build a normalized notification event message and publish it without disrupting caller flow.
     */
    private void dispatchNotification(
            Long userId,
            Long orgId,
            String orgName,
            String bizType,
            Long bizId,
            String targetPath,
            String title,
            String content
    ) {
        if (userId == null) {
            return;
        }

        try {
            String resolvedOrgName = resolveOrgName(orgId, orgName);
            String resolvedTargetPath = StringUtils.hasText(targetPath)
                    ? targetPath.trim()
                    : resolveDefaultTargetPath(bizType, bizId);

            NotificationEventMessage message = NotificationEventMessage.builder()
                    .eventId(generateEventId())
                    .userId(userId)
                    .orgId(orgId)
                    .orgName(resolvedOrgName)
                    .bizType(bizType)
                    .bizId(bizId)
                    .contractId(extractContractId(bizType, bizId, resolvedTargetPath))
                    .taskId(extractTaskId(resolvedTargetPath))
                    .title(title)
                    .content(content)
                    .targetPath(resolvedTargetPath)
                    .createdAt(LocalDateTime.now())
                    .build();

            streamPublisher.publish(message);
        } catch (Exception ex) {
            log.warn("Failed to dispatch notification for userId={}, orgId={}", userId, orgId, ex);
        }
    }

    /**
     * Resolve display organization name from parameter or sys_organization lookup.
     */
    private String resolveOrgName(Long orgId, String explicitOrgName) {
        if (StringUtils.hasText(explicitOrgName)) {
            return explicitOrgName.trim();
        }
        if (orgId == null || organizationMapper == null) {
            return null;
        }
        SysOrganization org = organizationMapper.selectById(orgId);
        if (org == null || !StringUtils.hasText(org.getOrgName())) {
            return null;
        }
        return org.getOrgName();
    }

    /**
     * Compute a sensible fallback frontend route when callers do not supply targetPath explicitly.
     */
    private String resolveDefaultTargetPath(String bizType, Long bizId) {
        if (!StringUtils.hasText(bizType)) {
            return "/employee/notifications";
        }

        String normalized = bizType.trim().toUpperCase();
        if (ContractWorkflowConstants.NOTIFY_BIZ_SEAL_PENDING.equals(normalized)) {
            return bizId != null ? "/contracts/detail/" + bizId : "/contracts/list";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_SIGN_TASK.equals(normalized)) {
            return bizId != null ? "/employee/sign/" + bizId : "/employee/contracts";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_SIGNED.equals(normalized)
                || ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN.equals(normalized)) {
            return bizId != null ? "/contracts/detail/" + bizId : "/contracts/list";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_TEMPLATE_PUBLISHED.equals(normalized)) {
            return "/templates";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT.equals(normalized)) {
            return "/amendments";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_ORG_JOIN_REQUEST.equals(normalized)) {
            return "/org/users?memberStatus=PENDING_APPROVAL";
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_MEMBER_CHANGE.equals(normalized)) {
            return "/org/users";
        }
        return "/employee/notifications";
    }

    /**
     * Extract contract ID from targetPath or contract-scoped bizType metadata.
     */
    private Long extractContractId(String bizType, Long bizId, String targetPath) {
        Long fromSignPath = extractTrailingPathId(targetPath, "/employee/sign/");
        if (fromSignPath != null) {
            return fromSignPath;
        }
        Long fromDetailPath = extractTrailingPathId(targetPath, "/contracts/detail/");
        if (fromDetailPath != null) {
            return fromDetailPath;
        }
        if (ContractWorkflowConstants.NOTIFY_BIZ_SIGN_TASK.equals(bizType)
                || ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_SIGNED.equals(bizType)
                || ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN.equals(bizType)) {
            return bizId;
        }
        return null;
    }

    /**
     * Extract taskId query parameter from targetPath when present.
     */
    private Long extractTaskId(String targetPath) {
        if (!StringUtils.hasText(targetPath)) {
            return null;
        }
        int queryIdx = targetPath.indexOf('?');
        if (queryIdx < 0 || queryIdx >= targetPath.length() - 1) {
            return null;
        }
        String query = targetPath.substring(queryIdx + 1);
        for (String pair : query.split("&")) {
            if (pair.startsWith("taskId=")) {
                return parseLongSafely(pair.substring("taskId=".length()));
            }
        }
        return null;
    }

    /**
     * Parse the numeric path segment immediately following a known route prefix.
     */
    private Long extractTrailingPathId(String targetPath, String prefix) {
        if (!StringUtils.hasText(targetPath) || !targetPath.startsWith(prefix)) {
            return null;
        }
        String remainder = targetPath.substring(prefix.length());
        int cutIdx = remainder.indexOf('?');
        if (cutIdx >= 0) {
            remainder = remainder.substring(0, cutIdx);
        }
        int slashIdx = remainder.indexOf('/');
        if (slashIdx >= 0) {
            remainder = remainder.substring(0, slashIdx);
        }
        return parseLongSafely(remainder);
    }

    /**
     * Parse a positive Long string safely or return null when invalid.
     */
    private Long parseLongSafely(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        try {
            long parsed = Long.parseLong(rawValue.trim());
            if (parsed <= 0L) {
                return null;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * Generate a unique 32-character event ID for idempotent notification delivery.
     */
    private String generateEventId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
