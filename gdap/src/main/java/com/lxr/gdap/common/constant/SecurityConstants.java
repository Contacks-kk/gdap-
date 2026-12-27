package com.lxr.gdap.common.constant;

/**
 * Security, JWT claim, and multi-tenant authentication header constants.
 */
public final class SecurityConstants {

    public static final String BEARER_PREFIX = "Bearer ";
    public static final String TOKEN_TYPE_BEARER = "Bearer";
    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String HEADER_ORG_ID = "X-Org-Id";
    public static final String SCHEME_BEARER = "bearer";
    public static final String FORMAT_JWT = "JWT";

    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_REAL_NAME = "realName";

    public static final String PROFILE_PROD = "prod";
    public static final int MIN_JWT_SECRET_BYTES = 32;

    /**
     * Prevent instantiation of constants utility class.
     */
    private SecurityConstants() {
    }
}
