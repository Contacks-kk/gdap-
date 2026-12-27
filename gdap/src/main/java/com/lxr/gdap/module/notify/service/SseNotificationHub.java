package com.lxr.gdap.module.notify.service;

import com.lxr.gdap.module.notify.entity.Notification;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe SSE connection registry and heartbeat broadcaster for real-time user notifications.
 */
@Slf4j
@Service
public class SseNotificationHub {

    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L;
    private static final long HEARTBEAT_INTERVAL_SECONDS = 25L;
    private static final String EVENT_NOTIFICATION = "notification";

    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeatExecutor;

    /**
     * Initialize the SSE notification hub with a lightweight daemon heartbeat scheduler.
     */
    public SseNotificationHub() {
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "gdap-sse-heartbeat");
            thread.setDaemon(true);
            return thread;
        });

        // Send periodic SSE ping comments to keep proxy and browser connections alive
        this.heartbeatExecutor.scheduleAtFixedRate(
                this::sendHeartbeats,
                HEARTBEAT_INTERVAL_SECONDS,
                HEARTBEAT_INTERVAL_SECONDS,
                TimeUnit.SECONDS
        );
    }

    /**
     * Register a new SSE emitter subscribed to notifications for the specified user.
     */
    public SseEmitter subscribe(Long userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> userEmitters = emittersByUser.computeIfAbsent(
                userId,
                key -> new CopyOnWriteArrayList<>()
        );
        userEmitters.add(emitter);

        // Detach emitter automatically on normal completion, timeout, or transport error
        emitter.onCompletion(() -> removeEmitter(userId, emitter));
        emitter.onTimeout(() -> {
            removeEmitter(userId, emitter);
            completeQuietly(emitter);
        });
        emitter.onError(ex -> removeEmitter(userId, emitter));

        // Flush initial SSE comment so the client immediately knows the stream is established
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException | IllegalStateException ex) {
            removeEmitter(userId, emitter);
            completeQuietly(emitter);
        }

        return emitter;
    }

    /**
     * Push a persisted notification event to all active SSE connections owned by the user.
     */
    public void push(Long userId, Notification notification) {
        if (userId == null || notification == null) {
            return;
        }

        CopyOnWriteArrayList<SseEmitter> userEmitters = emittersByUser.get(userId);
        if (userEmitters == null || userEmitters.isEmpty()) {
            return;
        }

        String sseEventId = StringUtils.hasText(notification.getEventId())
                ? notification.getEventId()
                : (notification.getId() != null ? String.valueOf(notification.getId()) : null);

        // Broadcast notification JSON payload and prune disconnected emitters immediately
        for (SseEmitter emitter : userEmitters) {
            try {
                SseEmitter.SseEventBuilder event = SseEmitter.event()
                        .name(EVENT_NOTIFICATION)
                        .data(notification, MediaType.APPLICATION_JSON);
                if (sseEventId != null) {
                    event.id(sseEventId);
                }
                emitter.send(event);
            } catch (IOException | IllegalStateException ex) {
                removeEmitter(userId, emitter);
                completeQuietly(emitter);
            }
        }
    }

    /**
     * Broadcast lightweight ping comments to all registered SSE emitters.
     */
    private void sendHeartbeats() {
        try {
            for (Map.Entry<Long, CopyOnWriteArrayList<SseEmitter>> entry : emittersByUser.entrySet()) {
                Long userId = entry.getKey();
                CopyOnWriteArrayList<SseEmitter> userEmitters = entry.getValue();
                for (SseEmitter emitter : userEmitters) {
                    try {
                        emitter.send(SseEmitter.event().comment("ping"));
                    } catch (IOException | IllegalStateException ex) {
                        removeEmitter(userId, emitter);
                        completeQuietly(emitter);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("SSE heartbeat sweep encountered an error: {}", ex.getMessage());
        }
    }

    /**
     * Remove a closed or failed emitter and clean up empty user buckets.
     */
    private void removeEmitter(Long userId, SseEmitter emitter) {
        emittersByUser.computeIfPresent(userId, (key, list) -> {
            list.remove(emitter);
            if (list.isEmpty()) {
                return null;
            }
            return list;
        });
    }

    /**
     * Complete an emitter safely without propagating shutdown exceptions.
     */
    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // Connection already closed by client or servlet container
        }
    }

    /**
     * Stop the heartbeat scheduler and complete all open SSE emitters on application shutdown.
     */
    @PreDestroy
    public void shutdown() {
        heartbeatExecutor.shutdownNow();

        // Complete all open emitters so servlet threads release cleanly
        for (CopyOnWriteArrayList<SseEmitter> userEmitters : emittersByUser.values()) {
            for (SseEmitter emitter : userEmitters) {
                completeQuietly(emitter);
            }
        }
        emittersByUser.clear();
    }
}
