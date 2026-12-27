package com.lxr.gdap.module.notify.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.notify.dto.NotificationEventMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.RedisConnectionCommands;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Managed Redis Stream consumer group worker persisting notifications idempotently and pushing SSE updates.
 */
@Slf4j
@Service
public class NotificationStreamConsumer implements SmartLifecycle {

    private static final String DEFAULT_CONSUMER_GROUP = "gdap-notify-group";
    private static final int READ_BATCH_COUNT = 20;
    private static final Duration READ_BLOCK_TIMEOUT = Duration.ofSeconds(2);
    private static final long RETRY_BACKOFF_MS = 1_000L;
    private static final long SHUTDOWN_JOIN_TIMEOUT_MS = 3_000L;

    private final GdapProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<NotificationService> notificationServiceProvider;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean pollErrorWarned = new AtomicBoolean(false);
    private Thread consumerThread;

    /**
     * Construct Redis Stream consumer with lazy NotificationService provider to avoid bean cycles.
     */
    public NotificationStreamConsumer(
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
     * Probe Redis connectivity, initialize the consumer group, and start background XREADGROUP polling.
     */
    @Override
    public void start() {
        if (running.get()) {
            return;
        }

        // Stay completely inactive when Redis or stream mode is disabled
        if (!properties.getRedis().isEnabled() || !properties.getRedis().isStreamEnabled()) {
            log.info("Redis Stream notification consumer disabled by configuration");
            return;
        }

        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis == null) {
            log.warn("Redis Stream notification consumer inactive: StringRedisTemplate bean is unavailable");
            return;
        }

        String streamKey = resolveStreamKey();
        String groupName = resolveConsumerGroup();

        // Probe Redis once on startup and ensure the consumer group exists with MKSTREAM
        try {
            String pong = redis.execute((RedisCallback<String>) RedisConnectionCommands::ping);
            if (!StringUtils.hasText(pong)) {
                log.warn("Redis Stream notification consumer inactive: empty PING response from Redis");
                return;
            }
            ensureConsumerGroup(redis, streamKey, groupName);
        } catch (Exception ex) {
            log.warn("Redis Stream notification consumer inactive because Redis is unreachable: {}", ex.getMessage());
            return;
        }

        // Launch daemon thread for non-blocking graceful lifecycle management
        String consumerName = buildConsumerName();
        running.set(true);
        consumerThread = new Thread(
                () -> consumeLoop(redis, streamKey, groupName, consumerName),
                "gdap-notify-stream-consumer"
        );
        consumerThread.setDaemon(true);
        consumerThread.start();
        log.info("Redis Stream notification consumer started (stream={}, group={}, consumer={})",
                streamKey, groupName, consumerName);
    }

    /**
     * Signal the consumer loop to stop and wait briefly for clean thread exit.
     */
    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        Thread thread = consumerThread;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(SHUTDOWN_JOIN_TIMEOUT_MS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        consumerThread = null;
    }

    /**
     * Return whether the Redis Stream consumer loop is currently active.
     */
    @Override
    public boolean isRunning() {
        return running.get();
    }

    /**
     * Start after core infrastructure beans and stop before them.
     */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }

    /**
     * Create the consumer group starting from 0-0 with MKSTREAM, ignoring BUSYGROUP if already created.
     */
    private void ensureConsumerGroup(StringRedisTemplate redis, String streamKey, String groupName) {
        try {
            redis.opsForStream().createGroup(streamKey, ReadOffset.from("0-0"), groupName);
        } catch (Exception ex) {
            if (isBusyGroupError(ex)) {
                return;
            }
            throw ex;
        }
    }

    /**
     * Continuously read pending new entries from the Redis Stream consumer group until stopped.
     */
    private void consumeLoop(
            StringRedisTemplate redis,
            String streamKey,
            String groupName,
            String consumerName
    ) {
        Consumer consumer = Consumer.from(groupName, consumerName);
        StreamReadOptions readOptions = StreamReadOptions.empty()
                .count(READ_BATCH_COUNT)
                .block(READ_BLOCK_TIMEOUT);
        StreamOffset<String> streamOffset = StreamOffset.create(streamKey, ReadOffset.lastConsumed());

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                List<MapRecord<String, Object, Object>> records =
                        redis.opsForStream().read(consumer, readOptions, streamOffset);
                pollErrorWarned.set(false);

                if (records == null || records.isEmpty()) {
                    continue;
                }

                for (MapRecord<String, Object, Object> record : records) {
                    processRecord(redis, streamKey, groupName, record);
                }
            } catch (Exception ex) {
                if (!running.get() || Thread.currentThread().isInterrupted()) {
                    break;
                }
                if (pollErrorWarned.compareAndSet(false, true)) {
                    log.warn("Redis Stream consumer poll failed for stream={}: {}", streamKey, ex.getMessage());
                }
                sleepQuietly(RETRY_BACKOFF_MS);
            }
        }
    }

    /**
     * Deserialize a single stream record, persist idempotently, and acknowledge on success or permanent payload error.
     */
    private void processRecord(
            StringRedisTemplate redis,
            String streamKey,
            String groupName,
            MapRecord<String, Object, Object> record
    ) {
        Object rawPayload = record.getValue() != null
                ? record.getValue().get(NotificationStreamPublisher.FIELD_PAYLOAD)
                : null;
        if (rawPayload == null || !StringUtils.hasText(String.valueOf(rawPayload))) {
            log.warn("Skipping empty Redis Stream notification record id={}", record.getId());
            acknowledgeQuietly(redis, streamKey, groupName, record);
            return;
        }

        NotificationEventMessage message;
        try {
            message = objectMapper.readValue(String.valueOf(rawPayload), NotificationEventMessage.class);
        } catch (Exception ex) {
            log.warn("Dropping unparseable Redis Stream notification record id={}: {}", record.getId(), ex.getMessage());
            acknowledgeQuietly(redis, streamKey, groupName, record);
            return;
        }

        // Persist idempotently (which pushes SSE on newly inserted rows) before acknowledging
        try {
            NotificationService notificationService = notificationServiceProvider.getObject();
            notificationService.persistIdempotent(message);
            acknowledgeQuietly(redis, streamKey, groupName, record);
        } catch (Exception ex) {
            log.warn("Failed to process Redis Stream notification record id={}, leaving unacked: {}",
                    record.getId(), ex.getMessage());
        }
    }

    /**
     * Acknowledge a processed Redis Stream record without crashing the consumer loop on transient ACK errors.
     */
    private void acknowledgeQuietly(
            StringRedisTemplate redis,
            String streamKey,
            String groupName,
            MapRecord<String, Object, Object> record
    ) {
        try {
            redis.opsForStream().acknowledge(streamKey, groupName, record.getId());
        } catch (Exception ex) {
            log.warn("Failed to XACK Redis Stream record id={}: {}", record.getId(), ex.getMessage());
        }
    }

    /**
     * Inspect an exception cause chain to detect Redis BUSYGROUP responses.
     */
    private boolean isBusyGroupError(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains("BUSYGROUP")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Sleep for a short backoff duration while respecting thread interruption during shutdown.
     */
    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Resolve the configured notification stream key with default fallback.
     */
    private String resolveStreamKey() {
        String configured = properties.getRedis().getNotifyStreamKey();
        if (StringUtils.hasText(configured)) {
            return configured.trim();
        }
        return NotificationStreamPublisher.DEFAULT_STREAM_KEY;
    }

    /**
     * Resolve the configured consumer group name with default fallback.
     */
    private String resolveConsumerGroup() {
        String configured = properties.getRedis().getNotifyConsumerGroup();
        if (StringUtils.hasText(configured)) {
            return configured.trim();
        }
        return DEFAULT_CONSUMER_GROUP;
    }

    /**
     * Build a unique consumer instance identifier scoped to this JVM process.
     */
    private String buildConsumerName() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        try {
            String host = InetAddress.getLocalHost().getHostName();
            if (StringUtils.hasText(host)) {
                return host + "-" + suffix;
            }
        } catch (Exception ignored) {
            // Fall back to static prefix when hostname resolution is unavailable
        }
        return "gdap-node-" + suffix;
    }
}
