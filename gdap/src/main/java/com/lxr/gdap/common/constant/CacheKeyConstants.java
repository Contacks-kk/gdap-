package com.lxr.gdap.common.constant;

/**
 * Cache and distributed lock key constants scoped by organization where applicable.
 */
public final class CacheKeyConstants {

    public static final String DASHBOARD_SUMMARY_PREFIX = "dashboard:summary:";
    public static final String ORG_PERM_PREFIX = "org:perm:";
    public static final String JWT_BLACKLIST_PREFIX = "jwt:blacklist:";
    public static final String VERIFY_LOCK_PREFIX = "verify:lock:";
    public static final String KEY_SEPARATOR = ":";
    public static final String BLACKLIST_MARKER = "1";
    public static final String VERIFY_LOCK_ANY_TARGET = "any";

    /**
     * Build tenant-scoped dashboard summary cache key.
     */
    public static String dashboardSummaryKey(Long orgId) {
        return DASHBOARD_SUMMARY_PREFIX + (orgId == null ? "global" : orgId);
    }

    /**
     * Build cached permission key for a user within a specific organization.
     */
    public static String orgPermKey(Long orgId, Long userId) {
        return ORG_PERM_PREFIX + orgId + KEY_SEPARATOR + userId;
    }

    /**
     * Prevent instantiation of constants utility class.
     */
    private CacheKeyConstants() {
    }
}
