package com.lxr.gdap.common.util;

import com.lxr.gdap.common.constant.CommonConstants;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * Utility for extracting HTTP client metadata and trace identifiers.
 */
public final class RequestMetaUtils {

    private static final String HEADER_FORWARDED_FOR = "X-Forwarded-For";
    private static final String HEADER_REAL_IP = "X-Real-IP";
    private static final String HEADER_USER_AGENT = "User-Agent";
    private static final String HEADER_TRACE_ID = "X-Trace-Id";

    /**
     * Prevent instantiation of utility class.
     */
    private RequestMetaUtils() {
    }

    /**
     * Resolve client IP address from reverse proxy headers or remote address.
     */
    public static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return CommonConstants.UNKNOWN_CLIENT_IP;
        }

        // Inspect proxy headers before falling back to socket address
        String forwardedFor = request.getHeader(HEADER_FORWARDED_FOR);
        if (StringUtils.hasText(forwardedFor)) {
            String[] parts = forwardedFor.split(",");
            if (parts.length > 0 && StringUtils.hasText(parts[0])) {
                return parts[0].trim();
            }
        }

        String realIp = request.getHeader(HEADER_REAL_IP);
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * Resolve truncated User-Agent string from the current HTTP request.
     */
    public static String resolveUserAgent(HttpServletRequest request) {
        if (request == null) {
            return "";
        }

        String userAgent = request.getHeader(HEADER_USER_AGENT);
        if (!StringUtils.hasText(userAgent)) {
            return "";
        }
        if (userAgent.length() > CommonConstants.MAX_USER_AGENT_LENGTH) {
            return userAgent.substring(0, CommonConstants.MAX_USER_AGENT_LENGTH);
        }
        return userAgent;
    }

    /**
     * Resolve request trace ID header or generate a new compact UUID.
     */
    public static String resolveTraceId(HttpServletRequest request) {
        if (request != null) {
            String traceId = request.getHeader(HEADER_TRACE_ID);
            if (StringUtils.hasText(traceId)) {
                return traceId.trim();
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
