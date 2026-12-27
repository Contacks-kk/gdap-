package com.lxr.gdap.security;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Helper for accessing the currently authenticated user principal.
 */
public final class SecurityUtils {

    /**
     * Prevent instantiation of utility class.
     */
    private SecurityUtils() {
    }

    /**
     * Return current LoginUser or null when request is unauthenticated.
     */
    public static LoginUser getCurrentUserOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof LoginUser loginUser) {
            return loginUser;
        }
        return null;
    }

    /**
     * Return current authenticated LoginUser or throw UNAUTHORIZED exception.
     */
    public static LoginUser requireCurrentUser() {
        LoginUser user = getCurrentUserOrNull();
        if (user == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Authentication required");
        }
        return user;
    }

    /**
     * Return current authenticated user ID or null.
     */
    public static Long getCurrentUserIdOrNull() {
        LoginUser user = getCurrentUserOrNull();
        if (user == null) {
            return null;
        }
        return user.getUserId();
    }
}
