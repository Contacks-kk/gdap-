package com.lxr.gdap.module.notify.controller;

import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.module.notify.entity.Notification;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.notify.service.SseNotificationHub;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

/**
 * REST controller for personal in-app notifications with optional organization filter.
 */
@Tag(name = "Notifications", description = "In-app notification inbox endpoints")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final SseNotificationHub sseNotificationHub;

    /**
     * Construct notification controller.
     */
    public NotificationController(
            NotificationService notificationService,
            SseNotificationHub sseNotificationHub
    ) {
        this.notificationService = notificationService;
        this.sseNotificationHub  = sseNotificationHub;
    }

    /**
     * Open a real-time SSE stream for the authenticated user across all organizations.
     */
    @Operation(summary = "Subscribe to notification SSE stream")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return sseNotificationHub.subscribe(user.getUserId());
    }

    /**
     * List current user's paginated notifications optionally filtered by orgId, readStatus, or category.
     */
    @Operation(summary = "List my notifications")
    @GetMapping
    public Result<PageResult<Notification>> listMyNotifications(
            @RequestParam(required = false) Long orgId,
            @RequestParam(required = false) Integer readStatus,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(
                notificationService.listUserNotifications(user.getUserId(), orgId, readStatus, category, pageNum, pageSize)
        );
    }

    /**
     * Return unread notification count for the current user optionally filtered by orgId.
     */
    @Operation(summary = "Count unread notifications")
    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount(@RequestParam(required = false) Long orgId) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        long count = notificationService.countUnread(user.getUserId(), orgId);
        return Result.ok(Map.of("unreadCount", count));
    }

    /**
     * Mark a notification as read by its owning user.
     */
    @Operation(summary = "Mark notification as read")
    @RequestMapping(value = "/{id}/read", method = {RequestMethod.POST, RequestMethod.PUT})
    public Result<Void> markRead(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        notificationService.markAsRead(id, user.getUserId());
        return Result.ok();
    }

    /**
     * Mark all unread notifications as read for the current user (optionally filtered by orgId).
     */
    @Operation(summary = "Mark all notifications as read")
    @PostMapping("/read-all")
    public Result<Void> markAllRead(@RequestParam(required = false) Long orgId) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        notificationService.markAllAsRead(user.getUserId(), orgId);
        return Result.ok();
    }
}
