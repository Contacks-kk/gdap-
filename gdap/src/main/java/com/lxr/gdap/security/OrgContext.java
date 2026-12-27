package com.lxr.gdap.security;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import lombok.Builder;
import lombok.Data;

import java.util.Collections;
import java.util.Set;

/**
 * Thread-local holder for the active organization tenant context resolved from X-Org-Id.
 */
public final class OrgContext {

    private static final ThreadLocal<ContextData> HOLDER = new ThreadLocal<>();

    /**
     * Prevent instantiation of static context holder.
     */
    private OrgContext() {
    }

    /**
     * Bind resolved organization context to the current request thread.
     */
    public static void set(ContextData data) {
        HOLDER.set(data);
    }

    /**
     * Return current organization context or null when no X-Org-Id context is bound.
     */
    public static ContextData getOrNull() {
        return HOLDER.get();
    }

    /**
     * Return active organization ID or null.
     */
    public static Long getOrgIdOrNull() {
        ContextData data = HOLDER.get();
        if (data == null) {
            return null;
        }
        return data.getOrgId();
    }

    /**
     * Return active organization ID or throw ORG_CONTEXT_REQUIRED.
     */
    public static Long requireOrgId() {
        ContextData data = HOLDER.get();
        if (data == null || data.getOrgId() == null) {
            throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id is required");
        }
        return data.getOrgId();
    }

    /**
     * Return bound ContextData or throw ORG_CONTEXT_REQUIRED.
     */
    public static ContextData requireContext() {
        ContextData data = HOLDER.get();
        if (data == null || data.getOrgId() == null) {
            throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id is required");
        }
        return data;
    }

    /**
     * Return current member ID within the active organization or null.
     */
    public static Long getMemberIdOrNull() {
        ContextData data = HOLDER.get();
        if (data == null) {
            return null;
        }
        return data.getMemberId();
    }

    /**
     * Check whether the current member holds the specified permission code.
     */
    public static boolean hasPermission(String permCode) {
        ContextData data = HOLDER.get();
        if (data == null || data.getPermissions() == null) {
            return false;
        }
        return data.getPermissions().contains(permCode);
    }

    /**
     * Check whether the current member status is ACTIVE within an enabled organization.
     */
    public static boolean isActiveMember() {
        ContextData data = HOLDER.get();
        if (data == null) {
            return false;
        }
        return ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(data.getMemberStatus())
                && data.isOrgEnabled();
    }

    /**
     * Clear the thread-local organization context to avoid cross-request leakage.
     */
    public static void clear() {
        HOLDER.remove();
    }

    /**
     * Immutable snapshot of the resolved member and RBAC state inside an organization.
     */
    @Data
    @Builder
    public static class ContextData {

        private Long orgId;
        private String orgName;
        private boolean orgEnabled;
        private Long memberId;
        private Long deptId;
        private String memberStatus;
        @Builder.Default
        private Set<String> roleCodes = Collections.emptySet();
        @Builder.Default
        private Set<String> permissions = Collections.emptySet();
    }
}
