package com.lxr.gdap.security;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;

/**
 * AOP aspect enforcing organization context, membership state, and fine-grained RBAC permissions.
 */
@Aspect
@Component
@Order(10)
public class OrgPermissionAspect {

    /**
     * Validate @RequireOrgPerm requirements before executing guarded methods.
     */
    @Around("@annotation(com.lxr.gdap.security.RequireOrgPerm) || @within(com.lxr.gdap.security.RequireOrgPerm)")
    public Object enforcePermission(ProceedingJoinPoint joinPoint) throws Throwable {
        RequireOrgPerm annotation = resolveAnnotation(joinPoint);
        if (annotation == null) {
            return joinPoint.proceed();
        }

        // Verify organization context and membership eligibility
        OrgContext.ContextData context = OrgContext.getOrNull();
        if (annotation.requireOrg()) {
            if (context == null || context.getOrgId() == null) {
                throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id is required");
            }
            validateMembership(context, annotation.allowHistoricalRead());
        }

        // Verify fine-grained permission codes when specified
        String[] requiredPermissions = annotation.value();
        if (requiredPermissions != null && requiredPermissions.length > 0) {
            Set<String> granted = context != null && context.getPermissions() != null
                    ? context.getPermissions()
                    : Collections.emptySet();
            validatePermissionCodes(granted, requiredPermissions, annotation.requireAll());
        }

        return joinPoint.proceed();
    }

    /**
     * Resolve method-level @RequireOrgPerm first, falling back to declaring class annotation.
     */
    private RequireOrgPerm resolveAnnotation(ProceedingJoinPoint joinPoint) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        RequireOrgPerm methodAnnotation = AnnotationUtils.findAnnotation(method, RequireOrgPerm.class);
        if (methodAnnotation != null) {
            return methodAnnotation;
        }
        return AnnotationUtils.findAnnotation(joinPoint.getTarget().getClass(), RequireOrgPerm.class);
    }

    /**
     * Enforce active membership or optional historical LEFT read access.
     */
    private void validateMembership(OrgContext.ContextData context, boolean allowHistoricalRead) {
        if (!allowHistoricalRead) {
            if (!OrgContext.isActiveMember()) {
                throw new BusinessException(
                        ResultCode.ORG_ACCESS_REVOKED,
                        "Active membership in an enabled organization is required"
                );
            }
            return;
        }

        String status = context.getMemberStatus();
        boolean isActive = ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(status);
        boolean isLeft = ContractWorkflowConstants.MEMBER_STATUS_LEFT.equals(status);
        if (!isActive && !isLeft) {
            throw new BusinessException(
                    ResultCode.ORG_ACCESS_REVOKED,
                    "Organization membership is not eligible for access"
            );
        }
    }

    /**
     * Check whether granted permissions satisfy all-of or any-of requirement.
     */
    private void validatePermissionCodes(
            Set<String> granted,
            String[] requiredPermissions,
            boolean requireAll
    ) {
        if (requireAll) {
            for (String code : requiredPermissions) {
                if (!granted.contains(code)) {
                    throw new BusinessException(
                            ResultCode.PERMISSION_DENIED,
                            "Missing required permission: " + code
                    );
                }
            }
            return;
        }

        for (String code : requiredPermissions) {
            if (granted.contains(code)) {
                return;
            }
        }
        throw new BusinessException(
                ResultCode.PERMISSION_DENIED,
                "Missing any required permission: " + String.join(", ", requiredPermissions)
        );
    }
}
