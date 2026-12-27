package com.lxr.gdap.module.org.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.constant.RoleConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.dto.InvitationAcceptResponse;
import com.lxr.gdap.module.org.dto.InvitationCreateRequest;
import com.lxr.gdap.module.org.dto.InvitationPreviewResponse;
import com.lxr.gdap.module.org.dto.OrgInvitationDTO;
import com.lxr.gdap.module.org.entity.OrgInvitation;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.OrgMemberRole;
import com.lxr.gdap.module.org.entity.SysDepartment;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.entity.SysRole;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.OrgInvitationMapper;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.OrgMemberRoleMapper;
import com.lxr.gdap.module.org.mapper.SysDepartmentMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.org.mapper.SysRoleMapper;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.security.OrgAccessService;
import com.lxr.gdap.security.OrgContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Invitation token service supporting join-org links, join-and-sign claims, and sanitized public previews.
 */
@Service
public class OrgInvitationService {

    private static final int DEFAULT_EXPIRE_HOURS = 72;
    private static final int TOKEN_RANDOM_BYTES = CommonConstants.INVITE_TOKEN_LENGTH / 2;
    private static final Set<String> VALID_INVITE_TYPES = Set.of(
            ContractWorkflowConstants.INVITE_TYPE_JOIN_ORG,
            ContractWorkflowConstants.INVITE_TYPE_JOIN_AND_SIGN
    );

    private final SecureRandom secureRandom = new SecureRandom();

    private final OrgInvitationMapper invitationMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SysRoleMapper roleMapper;
    private final SysDepartmentMapper departmentMapper;
    private final SysUserMapper userMapper;
    private final OrgMemberMapper memberMapper;
    private final OrgMemberRoleMapper memberRoleMapper;
    private final LaborContractMapper contractMapper;
    private final ContractSignerMapper contractSignerMapper;
    private final SignTaskMapper signTaskMapper;
    private final OrgAccessService orgAccessService;
    private final NotificationService notificationService;

    /**
     * Construct invitation service.
     */
    public OrgInvitationService(
            OrgInvitationMapper invitationMapper,
            SysOrganizationMapper organizationMapper,
            SysRoleMapper roleMapper,
            SysDepartmentMapper departmentMapper,
            SysUserMapper userMapper,
            OrgMemberMapper memberMapper,
            OrgMemberRoleMapper memberRoleMapper,
            LaborContractMapper contractMapper,
            ContractSignerMapper contractSignerMapper,
            SignTaskMapper signTaskMapper,
            OrgAccessService orgAccessService,
            NotificationService notificationService
    ) {
        this.invitationMapper     = invitationMapper;
        this.organizationMapper   = organizationMapper;
        this.roleMapper           = roleMapper;
        this.departmentMapper     = departmentMapper;
        this.userMapper           = userMapper;
        this.memberMapper         = memberMapper;
        this.memberRoleMapper     = memberRoleMapper;
        this.contractMapper       = contractMapper;
        this.contractSignerMapper = contractSignerMapper;
        this.signTaskMapper       = signTaskMapper;
        this.orgAccessService     = orgAccessService;
        this.notificationService  = notificationService;
    }

    /**
     * List invitations created under the active organization.
     */
    public List<OrgInvitationDTO> listInvitations() {
        Long orgId = OrgContext.requireOrgId();
        List<OrgInvitation> invitations = invitationMapper.selectList(
                new LambdaQueryWrapper<OrgInvitation>()
                        .eq(OrgInvitation::getOrgId, orgId)
                        .orderByDesc(OrgInvitation::getCreatedAt)
                        .orderByDesc(OrgInvitation::getId)
                        .last(CommonConstants.LIMIT_MAX_LIST_SQL)
        );
        if (invitations == null || invitations.isEmpty()) {
            return Collections.emptyList();
        }
        return enrichInvitations(orgId, invitations);
    }

    /**
     * Generate a cryptographically random 32-character invitation token scoped to the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgInvitationDTO createInvitation(InvitationCreateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        Long creatorMemberId = OrgContext.getMemberIdOrNull();
        String inviteType = request.getInviteType().trim().toUpperCase(Locale.ROOT);
        if (!VALID_INVITE_TYPES.contains(inviteType)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported inviteType: " + inviteType);
        }

        // Resolve preset role (default to system EMPLOYEE role)
        SysRole presetRole = resolvePresetRole(orgId, request.getPresetRoleId());

        // Validate optional preset department belongs to active organization
        if (request.getPresetDeptId() != null) {
            SysDepartment dept = departmentMapper.selectOne(
                    new LambdaQueryWrapper<SysDepartment>()
                            .eq(SysDepartment::getId, request.getPresetDeptId())
                            .eq(SysDepartment::getOrgId, orgId)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (dept == null) {
                throw new BusinessException(
                        ResultCode.NOT_FOUND,
                        "Department not found in organization: " + request.getPresetDeptId()
                );
            }
        }

        // Validate target contract rules for JOIN_AND_SIGN invitations
        Long targetContractId = null;
        int maxUses = request.getMaxUses() != null ? request.getMaxUses() : 1;
        int requireApproval = Objects.equals(CommonConstants.FLAG_YES, request.getRequireApproval())
                ? CommonConstants.FLAG_YES
                : CommonConstants.FLAG_NO;

        if (ContractWorkflowConstants.INVITE_TYPE_JOIN_AND_SIGN.equals(inviteType)) {
            if (request.getTargetContractId() == null) {
                throw new BusinessException(
                        ResultCode.BAD_REQUEST,
                        "targetContractId is required for JOIN_AND_SIGN invitation"
                );
            }
            LaborContract contract = requireContractInOrg(orgId, request.getTargetContractId());
            targetContractId = contract.getId();
            maxUses = 1;
            requireApproval = CommonConstants.FLAG_NO;
        }

        // Determine expiration timestamp
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = resolveExpireAt(request, now);

        // Generate unpredictable random token without leaking contract ID
        String token = generateUniqueToken();
        OrgInvitation invitation = new OrgInvitation();
        invitation.setOrgId(orgId);
        invitation.setInviteToken(token);
        invitation.setInviteType(inviteType);
        invitation.setPresetRoleId(presetRole.getId());
        invitation.setPresetDeptId(request.getPresetDeptId());
        invitation.setTargetContractId(targetContractId);
        invitation.setBindPhone(normalizeOptional(request.getBindPhone()));
        invitation.setRequireApproval(requireApproval);
        invitation.setMaxUses(maxUses);
        invitation.setUsedCount(0);
        invitation.setExpireAt(expireAt);
        invitation.setStatus(ContractWorkflowConstants.INVITE_STATUS_ACTIVE);
        invitation.setRemark(normalizeOptional(request.getRemark()));
        invitation.setCreatedByMemberId(creatorMemberId);
        invitation.setCreatedAt(now);
        invitation.setUpdatedAt(now);
        invitationMapper.insert(invitation);

        return enrichInvitations(orgId, List.of(invitation)).get(0);
    }

    /**
     * Revoke an invitation strictly scoped to the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public void revokeInvitation(Long invitationId) {
        Long orgId = OrgContext.requireOrgId();
        OrgInvitation invitation = invitationMapper.selectOne(
                new LambdaQueryWrapper<OrgInvitation>()
                        .eq(OrgInvitation::getId, invitationId)
                        .eq(OrgInvitation::getOrgId, orgId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (invitation == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Invitation not found in organization: " + invitationId);
        }
        invitation.setStatus(ContractWorkflowConstants.INVITE_STATUS_REVOKED);
        invitation.setUpdatedAt(LocalDateTime.now());
        invitationMapper.updateById(invitation);
    }

    /**
     * Return a sanitized public preview for an invitation token without exposing sensitive identifiers.
     */
    public InvitationPreviewResponse previewInvitation(String token) {
        if (!StringUtils.hasText(token)) {
            return buildInvalidPreview("NOT_FOUND");
        }
        OrgInvitation invitation = findByToken(token.trim());
        if (invitation == null) {
            return buildInvalidPreview("NOT_FOUND");
        }

        SysOrganization org = organizationMapper.selectById(invitation.getOrgId());
        String roleName = null;
        if (invitation.getPresetRoleId() != null) {
            SysRole role = roleMapper.selectById(invitation.getPresetRoleId());
            if (role != null) {
                roleName = role.getRoleName();
            }
        }

        String contractTitleMasked = null;
        boolean hasContract = invitation.getTargetContractId() != null;
        boolean contractAvailable = true;
        if (hasContract) {
            LaborContract contract = contractMapper.selectOne(
                    new LambdaQueryWrapper<LaborContract>()
                            .eq(LaborContract::getId, invitation.getTargetContractId())
                            .eq(LaborContract::getOrgId, invitation.getOrgId())
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (contract == null) {
                contractAvailable = false;
            } else {
                contractTitleMasked = maskContractTitle(contract.getTitle());
            }
        }

        // Compute current validity reason cleanly
        String invalidReason = evaluateInvalidReason(invitation, org, contractAvailable);
        return InvitationPreviewResponse.builder()
                .orgName(org != null ? org.getOrgName() : null)
                .inviteType(invitation.getInviteType())
                .presetRoleName(roleName)
                .hasContract(hasContract)
                .contractTitleMasked(contractTitleMasked)
                .bindPhoneMasked(maskPhone(invitation.getBindPhone()))
                .requireApproval(Objects.equals(CommonConstants.FLAG_YES, invitation.getRequireApproval()))
                .valid(invalidReason == null)
                .invalidReason(invalidReason)
                .expireAt(invitation.getExpireAt())
                .build();
    }

    /**
     * Accept an invitation for an authenticated global user, enroll membership, and optionally claim a contract.
     */
    @Transactional(rollbackFor = Exception.class)
    public InvitationAcceptResponse acceptInvitation(String token, Long userId) {
        if (!StringUtils.hasText(token)) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation token is required");
        }
        OrgInvitation invitation = findByToken(token.trim());
        if (invitation == null) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation token not found");
        }

        // Validate lifecycle status, expiration, and remaining quota
        LocalDateTime now = LocalDateTime.now();
        if (!ContractWorkflowConstants.INVITE_STATUS_ACTIVE.equals(invitation.getStatus())) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation is no longer active");
        }
        if (invitation.getExpireAt() == null || !invitation.getExpireAt().isAfter(now)) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation token has expired");
        }
        if (invitation.getUsedCount() >= invitation.getMaxUses()) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation usage limit reached");
        }

        // Validate target organization is active
        SysOrganization org = organizationMapper.selectById(invitation.getOrgId());
        if (org == null || !Objects.equals(CommonConstants.STATUS_ENABLED, org.getStatus())) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Target organization is unavailable");
        }

        // Verify optional bind phone matches authenticated user's phone
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "User not found");
        }
        if (StringUtils.hasText(invitation.getBindPhone())) {
            String expectedPhone = invitation.getBindPhone().trim();
            String actualPhone = user.getPhone() != null ? user.getPhone().trim() : "";
            if (!expectedPhone.equals(actualPhone)) {
                throw new BusinessException(
                        ResultCode.INVITATION_INVALID,
                        "Account phone number does not match invitation binding"
                );
            }
        }

        // Snapshot prior membership state so notifications only fire on real status transitions
        OrgMember existingBefore = memberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, invitation.getOrgId())
                        .eq(OrgMember::getUserId, userId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        String previousStatus = existingBefore != null ? existingBefore.getMemberStatus() : null;

        // Create or reactivate organization membership and assign preset role
        SysRole assignedRole = resolvePresetRole(invitation.getOrgId(), invitation.getPresetRoleId());
        OrgMember member = upsertMemberForInvitation(invitation, userId, now);
        ensureMemberRole(invitation.getOrgId(), member.getId(), assignedRole.getId(), now);

        // Claim unassigned contract, signer, and employee sign task for JOIN_AND_SIGN
        Long claimedContractId = null;
        if (ContractWorkflowConstants.INVITE_TYPE_JOIN_AND_SIGN.equals(invitation.getInviteType())
                && invitation.getTargetContractId() != null) {
            claimedContractId = claimContractForMember(
                    invitation.getOrgId(),
                    invitation.getTargetContractId(),
                    member.getId(),
                    userId,
                    now
            );
        }

        // Atomically consume invitation use and mark EXHAUSTED when reaching max_uses
        int updated = invitationMapper.update(
                null,
                new LambdaUpdateWrapper<OrgInvitation>()
                        .eq(OrgInvitation::getId, invitation.getId())
                        .eq(OrgInvitation::getStatus, ContractWorkflowConstants.INVITE_STATUS_ACTIVE)
                        .apply("used_count < max_uses")
                        .setSql("used_count = used_count + 1")
                        .setSql("status = CASE WHEN used_count + 1 >= max_uses THEN 'EXHAUSTED' ELSE status END")
                        .set(OrgInvitation::getUpdatedAt, now)
        );
        if (updated == 0) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "Invitation has already been consumed");
        }

        // Evict cached permissions so new membership and roles apply immediately
        orgAccessService.evictOrgPermCache(invitation.getOrgId(), userId);

        // Notify org managers about join approval requests or direct membership additions
        notifyManagersOnInvitationAccept(org, user, member, previousStatus);

        String redirectPath = resolveRedirectPath(member.getMemberStatus(), claimedContractId);
        return InvitationAcceptResponse.builder()
                .orgId(invitation.getOrgId())
                .memberId(member.getId())
                .memberStatus(member.getMemberStatus())
                .contractId(claimedContractId)
                .redirectPath(redirectPath)
                .build();
    }

    /**
     * Create or update organization membership when accepting an invitation.
     */
    private OrgMember upsertMemberForInvitation(OrgInvitation invitation, Long userId, LocalDateTime now) {
        boolean needsApproval = ContractWorkflowConstants.INVITE_TYPE_JOIN_ORG.equals(invitation.getInviteType())
                && Objects.equals(CommonConstants.FLAG_YES, invitation.getRequireApproval());
        String desiredStatus = needsApproval
                ? ContractWorkflowConstants.MEMBER_STATUS_PENDING_APPROVAL
                : ContractWorkflowConstants.MEMBER_STATUS_ACTIVE;

        OrgMember existing = memberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, invitation.getOrgId())
                        .eq(OrgMember::getUserId, userId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (existing == null) {
            OrgMember created = new OrgMember();
            created.setOrgId(invitation.getOrgId());
            created.setUserId(userId);
            created.setDeptId(invitation.getPresetDeptId());
            created.setMemberStatus(desiredStatus);
            created.setJoinedAt(now);
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            memberMapper.insert(created);
            return created;
        }

        // Reject invitation bypass if the user was explicitly suspended in this org
        if (ContractWorkflowConstants.MEMBER_STATUS_SUSPENDED.equals(existing.getMemberStatus())) {
            throw new BusinessException(
                    ResultCode.ORG_ACCESS_REVOKED,
                    "Membership in this organization is suspended"
            );
        }

        // Preserve existing ACTIVE membership without downgrading to PENDING_APPROVAL
        if (ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(existing.getMemberStatus())) {
            return existing;
        }

        // Reactivate LEFT member or promote PENDING_APPROVAL when invite bypasses approval
        String nextStatus = ContractWorkflowConstants.MEMBER_STATUS_LEFT.equals(existing.getMemberStatus())
                ? desiredStatus
                : (needsApproval ? existing.getMemberStatus() : ContractWorkflowConstants.MEMBER_STATUS_ACTIVE);
        Long nextDeptId = existing.getDeptId() != null ? existing.getDeptId() : invitation.getPresetDeptId();
        memberMapper.update(
                null,
                new LambdaUpdateWrapper<OrgMember>()
                        .eq(OrgMember::getId, existing.getId())
                        .eq(OrgMember::getOrgId, invitation.getOrgId())
                        .set(OrgMember::getDeptId, nextDeptId)
                        .set(OrgMember::getMemberStatus, nextStatus)
                        .set(OrgMember::getJoinedAt, now)
                        .set(OrgMember::getLeftAt, null)
                        .set(OrgMember::getUpdatedAt, now)
        );
        return memberMapper.selectById(existing.getId());
    }

    /**
     * Assign the invitation preset role if the member does not already possess it.
     */
    private void ensureMemberRole(Long orgId, Long memberId, Long roleId, LocalDateTime now) {
        Long count = memberRoleMapper.selectCount(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .eq(OrgMemberRole::getMemberId, memberId)
                        .eq(OrgMemberRole::getRoleId, roleId)
        );
        if (count != null && count > 0L) {
            return;
        }
        OrgMemberRole binding = new OrgMemberRole();
        binding.setOrgId(orgId);
        binding.setMemberId(memberId);
        binding.setRoleId(roleId);
        binding.setCreatedAt(now);
        memberRoleMapper.insert(binding);
    }

    /**
     * Claim unassigned labor contract, employee signer, and employee sign tasks for the accepting member.
     */
    private Long claimContractForMember(
            Long orgId,
            Long contractId,
            Long memberId,
            Long userId,
            LocalDateTime now
    ) {
        LaborContract contract = requireContractInOrg(orgId, contractId);
        if (contract.getEmployeeUserId() != null && !contract.getEmployeeUserId().equals(userId)) {
            throw new BusinessException(
                    ResultCode.INVITATION_INVALID,
                    "Target contract has already been claimed by another user"
            );
        }

        // Bind contract employee references
        contract.setEmployeeMemberId(memberId);
        contract.setEmployeeUserId(userId);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);

        // Claim unassigned EMPLOYEE signer row
        List<ContractSigner> unassignedSigners = contractSignerMapper.selectList(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .eq(ContractSigner::getSignerRole, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE)
                        .isNull(ContractSigner::getUserId)
        );
        if (unassignedSigners != null) {
            for (ContractSigner signer : unassignedSigners) {
                signer.setOrgMemberId(memberId);
                signer.setUserId(userId);
                signer.setUpdatedAt(now);
                contractSignerMapper.updateById(signer);
            }
        }

        // Claim unassigned EMPLOYEE_SIGN tasks
        List<SignTask> unassignedTasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .in(SignTask::getTaskType, List.of(ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN))
                        .isNull(SignTask::getAssigneeUserId)
        );
        if (unassignedTasks != null) {
            for (SignTask task : unassignedTasks) {
                task.setAssigneeMemberId(memberId);
                task.setAssigneeUserId(userId);
                task.setUpdatedAt(now);
                signTaskMapper.updateById(task);
            }
        }

        return contract.getId();
    }

    /**
     * Notify active organization managers about pending join requests or newly joined members.
     */
    private void notifyManagersOnInvitationAccept(
            SysOrganization org,
            SysUser user,
            OrgMember member,
            String previousStatus
    ) {
        String nextStatus = member.getMemberStatus();
        if (Objects.equals(previousStatus, nextStatus)) {
            return;
        }

        Set<Long> managerUserIds = orgAccessService.findActiveUserIdsWithAnyPermission(
                org.getId(),
                Set.of(PermissionConstants.ORG_MEMBER_MANAGE, PermissionConstants.ORG_MANAGE)
        );
        if (managerUserIds.isEmpty()) {
            return;
        }

        String displayName = StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
        String userDesc = displayName + "（" + user.getUsername() + "）";

        if (ContractWorkflowConstants.MEMBER_STATUS_PENDING_APPROVAL.equals(nextStatus)) {
            String title = "新的加入组织申请";
            String content = userDesc + " 通过邀请链接申请加入「" + org.getOrgName() + "」，请前往成员管理审批。";
            String targetPath = "/org/users?memberStatus=PENDING_APPROVAL";
            for (Long managerUserId : managerUserIds) {
                notificationService.sendAsync(
                        managerUserId,
                        org.getId(),
                        org.getOrgName(),
                        ContractWorkflowConstants.NOTIFY_BIZ_ORG_JOIN_REQUEST,
                        member.getId(),
                        targetPath,
                        title,
                        content
                );
            }
            return;
        }

        if (ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(nextStatus)) {
            String title = "组织成员变动通知";
            String content = userDesc + " 已通过邀请加入「" + org.getOrgName() + "」。";
            for (Long managerUserId : managerUserIds) {
                if (Objects.equals(managerUserId, user.getId())) {
                    continue;
                }
                notificationService.sendAsync(
                        managerUserId,
                        org.getId(),
                        org.getOrgName(),
                        ContractWorkflowConstants.NOTIFY_BIZ_MEMBER_CHANGE,
                        member.getId(),
                        "/org/users",
                        title,
                        content
                );
            }
        }
    }

    /**
     * Resolve the post-acceptance redirect route for the frontend client.
     */
    private String resolveRedirectPath(String memberStatus, Long claimedContractId) {
        if (ContractWorkflowConstants.MEMBER_STATUS_PENDING_APPROVAL.equals(memberStatus)) {
            return "/select-org";
        }
        if (claimedContractId != null) {
            return "/employee/sign/" + claimedContractId;
        }
        return "/employee/contracts";
    }

    /**
     * Resolve valid preset role within system presets or active organization, defaulting to EMPLOYEE.
     */
    private SysRole resolvePresetRole(Long orgId, Long presetRoleId) {
        if (presetRoleId == null) {
            SysRole defaultRole = roleMapper.selectOne(
                    new LambdaQueryWrapper<SysRole>()
                            .isNull(SysRole::getOrgId)
                            .eq(SysRole::getRoleCode, RoleConstants.EMPLOYEE)
                            .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (defaultRole == null) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "System preset role EMPLOYEE is missing");
            }
            return defaultRole;
        }

        SysRole role = roleMapper.selectOne(
                new LambdaQueryWrapper<SysRole>()
                        .eq(SysRole::getId, presetRoleId)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (role == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid presetRoleId for organization: " + presetRoleId);
        }
        return role;
    }

    /**
     * Determine invitation expiration timestamp from explicit date or hour offset.
     */
    private LocalDateTime resolveExpireAt(InvitationCreateRequest request, LocalDateTime now) {
        if (request.getExpireAt() != null) {
            if (!request.getExpireAt().isAfter(now)) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "expireAt must be in the future");
            }
            return request.getExpireAt();
        }
        int hours = request.getExpireHours() != null ? request.getExpireHours() : DEFAULT_EXPIRE_HOURS;
        return now.plusHours(hours);
    }

    /**
     * Generate a unique cryptographically random 32-character hexadecimal invitation token.
     */
    private String generateUniqueToken() {
        HexFormat hexFormat = HexFormat.of();
        for (int attempt = 0; attempt < 5; attempt++) {
            byte[] randomBytes = new byte[TOKEN_RANDOM_BYTES];
            secureRandom.nextBytes(randomBytes);
            String candidate = hexFormat.formatHex(randomBytes);
            if (findByToken(candidate) == null) {
                return candidate;
            }
        }
        throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to generate unique invitation token");
    }

    /**
     * Load invitation entity by exact token string.
     */
    private OrgInvitation findByToken(String token) {
        return invitationMapper.selectOne(
                new LambdaQueryWrapper<OrgInvitation>()
                        .eq(OrgInvitation::getInviteToken, token)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Load a contract strictly scoped to the specified organization.
     */
    private LaborContract requireContractInOrg(Long orgId, Long contractId) {
        LaborContract contract = contractMapper.selectOne(
                new LambdaQueryWrapper<LaborContract>()
                        .eq(LaborContract::getId, contractId)
                        .eq(LaborContract::getOrgId, orgId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract not found in organization: " + contractId);
        }
        return contract;
    }

    /**
     * Determine whether an invitation is currently invalid and return a standardized reason code.
     */
    private String evaluateInvalidReason(
            OrgInvitation invitation,
            SysOrganization org,
            boolean contractAvailable
    ) {
        if (org == null || !Objects.equals(CommonConstants.STATUS_ENABLED, org.getStatus())) {
            return "ORG_DISABLED";
        }
        if (ContractWorkflowConstants.INVITE_STATUS_REVOKED.equals(invitation.getStatus())) {
            return "REVOKED";
        }
        if (ContractWorkflowConstants.INVITE_STATUS_EXHAUSTED.equals(invitation.getStatus())
                || invitation.getUsedCount() >= invitation.getMaxUses()) {
            return "EXHAUSTED";
        }
        if (ContractWorkflowConstants.INVITE_STATUS_EXPIRED.equals(invitation.getStatus())
                || invitation.getExpireAt() == null
                || !invitation.getExpireAt().isAfter(LocalDateTime.now())) {
            return "EXPIRED";
        }
        if (!ContractWorkflowConstants.INVITE_STATUS_ACTIVE.equals(invitation.getStatus())) {
            return "INVALID";
        }
        if (!contractAvailable) {
            return "CONTRACT_UNAVAILABLE";
        }
        return null;
    }

    /**
     * Build a minimal invalid invitation preview response without revealing metadata.
     */
    private InvitationPreviewResponse buildInvalidPreview(String reason) {
        return InvitationPreviewResponse.builder()
                .valid(false)
                .invalidReason(reason)
                .hasContract(false)
                .requireApproval(false)
                .build();
    }

    /**
     * Mask contract titles to avoid exposing employee names or sensitive terms on public preview.
     */
    private String maskContractTitle(String title) {
        if (!StringUtils.hasText(title)) {
            return null;
        }
        String trimmed = title.trim();
        if (trimmed.length() <= 4) {
            return trimmed.substring(0, 1) + "***";
        }
        return trimmed.substring(0, 4) + "***";
    }

    /**
     * Mask phone numbers to show only prefix and trailing digits.
     */
    private String maskPhone(String phone) {
        if (!StringUtils.hasText(phone)) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.length() < 7) {
            return "***";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    /**
     * Enrich invitation records with role, department, and contract display metadata.
     */
    private List<OrgInvitationDTO> enrichInvitations(Long orgId, List<OrgInvitation> invitations) {
        Set<Long> roleIds = invitations.stream()
                .map(OrgInvitation::getPresetRoleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> roleNameMap = new HashMap<>();
        if (!roleIds.isEmpty()) {
            List<SysRole> roles = roleMapper.selectList(
                    new LambdaQueryWrapper<SysRole>().in(SysRole::getId, roleIds)
            );
            if (roles != null) {
                for (SysRole role : roles) {
                    roleNameMap.put(role.getId(), role.getRoleName());
                }
            }
        }

        Set<Long> deptIds = invitations.stream()
                .map(OrgInvitation::getPresetDeptId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNameMap = new HashMap<>();
        if (!deptIds.isEmpty()) {
            List<SysDepartment> depts = departmentMapper.selectList(
                    new LambdaQueryWrapper<SysDepartment>()
                            .eq(SysDepartment::getOrgId, orgId)
                            .in(SysDepartment::getId, deptIds)
            );
            if (depts != null) {
                for (SysDepartment dept : depts) {
                    deptNameMap.put(dept.getId(), dept.getDeptName());
                }
            }
        }

        Set<Long> contractIds = invitations.stream()
                .map(OrgInvitation::getTargetContractId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LaborContract> contractMap = new HashMap<>();
        if (!contractIds.isEmpty()) {
            List<LaborContract> contracts = contractMapper.selectList(
                    new LambdaQueryWrapper<LaborContract>()
                            .eq(LaborContract::getOrgId, orgId)
                            .in(LaborContract::getId, contractIds)
            );
            if (contracts != null) {
                for (LaborContract contract : contracts) {
                    contractMap.put(contract.getId(), contract);
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();
        List<OrgInvitationDTO> result = new ArrayList<>();
        for (OrgInvitation item : invitations) {
            LaborContract contract = item.getTargetContractId() != null
                    ? contractMap.get(item.getTargetContractId())
                    : null;
            String effectiveStatus = item.getStatus();
            if (ContractWorkflowConstants.INVITE_STATUS_ACTIVE.equals(effectiveStatus)
                    && item.getExpireAt() != null
                    && !item.getExpireAt().isAfter(now)) {
                effectiveStatus = ContractWorkflowConstants.INVITE_STATUS_EXPIRED;
            }
            result.add(OrgInvitationDTO.builder()
                    .id(item.getId())
                    .orgId(item.getOrgId())
                    .inviteToken(item.getInviteToken())
                    .inviteType(item.getInviteType())
                    .presetRoleId(item.getPresetRoleId())
                    .presetRoleName(item.getPresetRoleId() != null ? roleNameMap.get(item.getPresetRoleId()) : null)
                    .presetDeptId(item.getPresetDeptId())
                    .presetDeptName(item.getPresetDeptId() != null ? deptNameMap.get(item.getPresetDeptId()) : null)
                    .targetContractId(item.getTargetContractId())
                    .targetContractNo(contract != null ? contract.getContractNo() : null)
                    .targetContractTitle(contract != null ? contract.getTitle() : null)
                    .bindPhone(item.getBindPhone())
                    .requireApproval(item.getRequireApproval())
                    .maxUses(item.getMaxUses())
                    .usedCount(item.getUsedCount())
                    .expireAt(item.getExpireAt())
                    .status(effectiveStatus)
                    .remark(item.getRemark())
                    .createdByMemberId(item.getCreatedByMemberId())
                    .createdAt(item.getCreatedAt())
                    .updatedAt(item.getUpdatedAt())
                    .build());
        }
        return result;
    }

    /**
     * Trim optional text inputs and collapse blanks to null.
     */
    private String normalizeOptional(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }
}
