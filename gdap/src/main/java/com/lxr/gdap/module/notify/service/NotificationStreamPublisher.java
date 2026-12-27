package com.lxr.gdap.module.notify.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.notify.dto.NotificationEventMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Publishes notification events to Redis Stream with approximate MAXLEN trimming and graceful direct fallback.
 */
@Slf4j
@Service
public class NotificationStreamPublisher {

    static final String DEFAULT_STREAM_KEY = "stream:notifications";
    static final String FIELD_EVENT_ID = "eventId";
    static final String FIELD_USER_ID = "userId";
    static final String FIELD_PAYLOAD = "payload";

    private static final long MIN_STREAM_MAX_LEN = 100L;
    private static final long REDIS_RETRY_COOLDOWN_MS = 15_000L;

    private final GdapProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<NotificationService> notificationServiceProvider;
    private final AtomicBoolean redisWarned = new AtomicBoolean(false);
    private volatile long skipRedisUntilMillis = 0L;

    /**
     * Construct Redis Stream publisher with lazy NotificationService provider to avoid bean cycles.
     */
    public NotificationStreamPublisher(
            GdapProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            ObjectProvider<NotificationService> notificationServiceProvider
    ) {
        this.properties                  = properties;
        this.redisTemplateProvider       = redisTemplateProvider;
        this.objectMapper                = objectMapper;
        this.notificationServiceProvider = notificationServiceProvider;
    }

    /**
     * Publish a notification event to Redis Stream, falling back directly to idempotent persistence when unavailable.
     */
    public void publish(NotificationEventMessage message) {
        if (message == null || message.getUserId() == null) {
            return;
        }

        // Bypass Redis completely when disabled or stream mode is turned off
        if (!isStreamEnabled()) {
            persistFallback(message);
            return;
        }

        long now = System.currentTimeMillis();
        if (now < skipRedisUntilMillis) {
            persistFallback(message);
            return;
        }

        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            logWarnOnce("Redis Stream enabled but StringRedisTemplate bean is unavailable; falling back to direct persistence");
            skipRedisUntilMillis = now + REDIS_RETRY_COOLDOWN_MS;
            persistFallback(message);
            return;
        }

        String streamKey = resolveStreamKey();
        long maxLen = Math.max(properties.getRedis().getNotifyStreamMaxLen(), MIN_STREAM_MAX_LEN);

        // Append serialized event payload to Redis Stream with approximate MAXLEN trimming
        try {
            String payloadJson = objectMapper.writeValueAsString(message);
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put(FIELD_EVENT_ID, message.getEventId() != null ? message.getEventId() : "");
            fields.put(FIELD_USER_ID, String.valueOf(message.getUserId()));
            fields.put(FIELD_PAYLOAD, payloadJson);

            MapRecord<String, String, String> record = StreamRecords.newRecord()
                    .ofMap(fields)
                    .withStreamKey(streamKey);
            RedisStreamCommands.XAddOptions options = RedisStreamCommands.XAddOptions
                    .maxlen(maxLen)
                    .approximateTrimming(true);
            redis.opsForStream().add(record, options);

            // Reset warning state once Redis recovers
            redisWarned.set(false);
            skipRedisUntilMillis = 0L;
        } catch (Exception ex) {
            skipRedisUntilMillis = now + REDIS_RETRY_COOLDOWN_MS;
            logWarnOnce("Redis Stream publish failed for stream=" + streamKey
                    + ", falling back to direct persistence: " + ex.getMessage());
            persistFallback(message);
        }
    }

    /**
     * Persist and push notification directly in-process when Redis Stream is disabled or unreachable.
     */
    private void persistFallback(NotificationEventMessage message) {
        NotificationService notificationService = notificationServiceProvider.getIfAvailable();
        if (notificationService == null) {
            log.warn("NotificationService unavailable during direct notification fallback for eventId={}", message.getEventId());
            return;
        }

        // Delegate to idempotent persistence which also triggers SSE push on new inserts
        try {
            notificationService.persistIdempotent(message);
        } catch (Exception ex) {
            log.warn("Failed to persist fallback notification for eventId={}: {}", message.getEventId(), ex.getMessage());
        }
    }

    /**
     * Check whether Redis and Redis Stream notifications are both enabled.
     */
    private boolean isStreamEnabled() {
        return properties.getRedis().isEnabled() && properties.getRedis().isStreamEnabled();
    }

    /**
     * Resolve the configured notification stream key with default fallback.
     */
    private String resolveStreamKey() {
        String configured = properties.getRedis().getNotifyStreamKey();
        if (StringUtils.hasText(configured)) {
            return configured.trim();
        }
        return DEFAULT_STREAM_KEY;
    }

    /**
     * Log a single concise warning per Redis outage window to avoid repeated log spam.
     */
    private void logWarnOnce(String message) {
        if (redisWarned.compareAndSet(false, true)) {
            log.warn(message);
        }
    }
}
