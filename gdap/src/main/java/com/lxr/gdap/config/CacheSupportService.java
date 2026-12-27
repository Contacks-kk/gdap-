package com.lxr.gdap.config;

import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.CommonConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cache, JWT blacklist, and idempotency lock facade with graceful local fallback when Redis is disabled or unreachable.
 */
@Slf4j
@Service
public class CacheSupportService {

    private static final int LOCAL_STORE_CLEANUP_THRESHOLD = 10_000;
    private static final long MIN_TTL_SECONDS = 1L;

    private final GdapProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Map<String, ExpiringEntry> localStore = new ConcurrentHashMap<>();

    /**
     * Initialize cache facade with optional Redis template provider.
     */
    public CacheSupportService(
            GdapProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider
    ) {
        this.properties            = properties;
        this.redisTemplateProvider = redisTemplateProvider;
    }

    /**
     * Put a string value with TTL into Redis or local fallback cache.
     */
    public void set(String key, String value, long ttlSeconds) {
        String fullKey = buildKey(key);
        long safeTtl = Math.max(ttlSeconds, MIN_TTL_SECONDS);

        // Attempt Redis write when enabled; fall back gracefully on error
        StringRedisTemplate redis = resolveRedisTemplate();
        if (redis != null) {
            try {
                redis.opsForValue().set(fullKey, value, Duration.ofSeconds(safeTtl));
                return;
            } catch (Exception ex) {
                log.warn("Redis set failed for key={}, falling back to local cache", fullKey, ex);
            }
        }

        // Write into local memory fallback and purge expired keys when threshold is exceeded
        purgeExpiredEntriesIfNeeded();
        long expireAt = System.currentTimeMillis() + (safeTtl * CommonConstants.MILLIS_PER_SECOND);
        localStore.put(fullKey, new ExpiringEntry(value, expireAt));
    }

    /**
     * Read a cached string value if present and not expired.
     */
    public String get(String key) {
        String fullKey = buildKey(key);

        // Attempt Redis read when enabled; fall back to local cache on error
        StringRedisTemplate redis = resolveRedisTemplate();
        if (redis != null) {
            try {
                return redis.opsForValue().get(fullKey);
            } catch (Exception ex) {
                log.warn("Redis get failed for key={}, falling back to local cache", fullKey, ex);
            }
        }

        return readLocal(fullKey);
    }

    /**
     * Check whether a key currently exists and has not expired.
     */
    public boolean exists(String key) {
        return get(key) != null;
    }

    /**
     * Delete a key from both Redis (if active) and local fallback cache.
     */
    public void delete(String key) {
        String fullKey = buildKey(key);
        localStore.remove(fullKey);

        // Remove key from Redis when enabled
        StringRedisTemplate redis = resolveRedisTemplate();
        if (redis != null) {
            try {
                redis.delete(fullKey);
            } catch (Exception ex) {
                log.warn("Redis delete failed for key={}", fullKey, ex);
            }
        }
    }

    /**
     * Acquire a short-lived idempotency or rate-limit lock using setIfAbsent semantics.
     */
    public boolean tryAcquireLock(String lockKey, String token, long ttlSeconds) {
        String fullKey = buildKey(lockKey);
        long safeTtl = Math.max(ttlSeconds, MIN_TTL_SECONDS);

        // Try distributed Redis lock first when enabled
        StringRedisTemplate redis = resolveRedisTemplate();
        if (redis != null) {
            try {
                Boolean acquired = redis.opsForValue().setIfAbsent(fullKey, token, Duration.ofSeconds(safeTtl));
                return Boolean.TRUE.equals(acquired);
            } catch (Exception ex) {
                log.warn("Redis lock failed for key={}, using local lock", fullKey, ex);
            }
        }

        // Local atomic fallback lock with expiration check
        purgeExpiredEntriesIfNeeded();
        long now = System.currentTimeMillis();
        long expireAt = now + (safeTtl * CommonConstants.MILLIS_PER_SECOND);
        ExpiringEntry created = new ExpiringEntry(token, expireAt);
        ExpiringEntry result = localStore.compute(fullKey, (k, existing) -> {
            if (existing == null || existing.expireAtMillis() <= now) {
                return created;
            }
            return existing;
        });
        return result == created;
    }

    /**
     * Record a revoked JWT token ID into the blacklist until its remaining expiration.
     */
    public void blacklistJwt(String jti, long remainingSeconds) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        set(
                CacheKeyConstants.JWT_BLACKLIST_PREFIX + jti,
                CacheKeyConstants.BLACKLIST_MARKER,
                Math.max(remainingSeconds, MIN_TTL_SECONDS)
        );
    }

    /**
     * Check whether a JWT token ID has been revoked via logout.
     */
    public boolean isJwtBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return exists(CacheKeyConstants.JWT_BLACKLIST_PREFIX + jti);
    }

    /**
     * Resolve active StringRedisTemplate only when gdap.redis.enabled is true.
     */
    private StringRedisTemplate resolveRedisTemplate() {
        if (!properties.getRedis().isEnabled()) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }

    /**
     * Read and lazily purge an expired entry from local memory store.
     */
    private String readLocal(String fullKey) {
        ExpiringEntry entry = localStore.get(fullKey);
        if (entry == null) {
            return null;
        }
        if (entry.expireAtMillis() <= System.currentTimeMillis()) {
            localStore.remove(fullKey, entry);
            return null;
        }
        return entry.value();
    }

    /**
     * Evict expired entries when local fallback map grows past cleanup threshold.
     */
    private void purgeExpiredEntriesIfNeeded() {
        if (localStore.size() < LOCAL_STORE_CLEANUP_THRESHOLD) {
            return;
        }
        long now = System.currentTimeMillis();
        localStore.entrySet().removeIf(entry -> entry.getValue().expireAtMillis() <= now);
    }

    /**
     * Prefix a logical key with the configured application namespace.
     */
    private String buildKey(String key) {
        return properties.getRedis().getKeyPrefix() + CacheKeyConstants.KEY_SEPARATOR + key;
    }

    private record ExpiringEntry(String value, long expireAtMillis) {
    }
}
