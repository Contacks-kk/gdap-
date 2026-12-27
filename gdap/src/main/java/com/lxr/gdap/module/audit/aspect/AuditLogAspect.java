package com.lxr.gdap.module.audit.aspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.RequestMetaUtils;
import com.lxr.gdap.module.audit.entity.AuditLog;
import com.lxr.gdap.module.audit.service.AuditLogService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgContext;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * AOP aspect capturing @AuditOperation controller calls with org context and masked request parameters.
 */
@Slf4j
@Aspect
@Component
public class AuditLogAspect {

    private static final int MAX_ROLE_CODE_LENGTH = 128;
    private static final int MAX_PERM_CODE_LENGTH = 64;
    private static final int MAX_PARAMS_LENGTH = 2000;
    private static final String MASKED_VALUE = "***";
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password",
            "passwordhash",
            "oldpassword",
            "newpassword",
            "token",
            "invitetoken",
            "accesstoken",
            "refreshtoken",
            "secret",
            "idcard",
            "idcardno",
            "idcardhash",
            "phone",
            "signerphone",
            "bindphone",
            "contactphone",
            "signatureimagebase64"
    );

    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    /**
     * Construct audit log AOP aspect.
     */
    public AuditLogAspect(AuditLogService auditLogService, ObjectMapper objectMapper) {
        this.auditLogService = auditLogService;
        this.objectMapper    = objectMapper;
    }

    /**
     * Intercept annotated controller methods and asynchronously record tenant-scoped execution telemetry.
     */
    @Around("@annotation(auditOperation)")
    public Object recordAudit(ProceedingJoinPoint joinPoint, AuditOperation auditOperation) throws Throwable {
        long startNanos = System.nanoTime();
        HttpServletRequest request = currentRequest();
        LoginUser loginUser = SecurityUtils.getCurrentUserOrNull();
        OrgContext.ContextData orgData = OrgContext.getOrNull();

        AuditLog entry = new AuditLog();
        entry.setTraceId(RequestMetaUtils.resolveTraceId(request));
        entry.setModuleName(auditOperation.module());
        entry.setActionName(auditOperation.action());
        entry.setClientIp(RequestMetaUtils.resolveClientIp(request));
        entry.setUserAgent(RequestMetaUtils.resolveUserAgent(request));
        entry.setCreatedAt(LocalDateTime.now());

        if (request != null) {
            entry.setRequestMethod(request.getMethod());
            entry.setRequestUri(request.getRequestURI());
        }
        if (loginUser != null) {
            entry.setUserId(loginUser.getUserId());
            entry.setUsername(loginUser.getUsername());
        }
        if (orgData != null) {
            entry.setOrgId(orgData.getOrgId());
            entry.setOrgMemberId(orgData.getMemberId());
            if (orgData.getRoleCodes() != null && !orgData.getRoleCodes().isEmpty()) {
                entry.setRoleCode(truncate(String.join(",", orgData.getRoleCodes()), MAX_ROLE_CODE_LENGTH));
            }
        }

        // Capture required permission code and masked request arguments before execution
        Method method = resolveMethod(joinPoint);
        if (method != null) {
            RequireOrgPerm permAnnotation = method.getAnnotation(RequireOrgPerm.class);
            if (permAnnotation != null && permAnnotation.value().length > 0) {
                entry.setPermissionCode(truncate(String.join(",", permAnnotation.value()), MAX_PERM_CODE_LENGTH));
            }
        }
        entry.setContractId(extractContractId(joinPoint, auditOperation.module()));
        entry.setRequestParams(buildMaskedParamsJson(joinPoint));

        // Execute target method and record outcome
        boolean skipAuditPersistence = false;
        try {
            Object result = joinPoint.proceed();
            entry.setSuccess(CommonConstants.AUDIT_SUCCESS);
            if (result instanceof Result<?> apiResult) {
                entry.setResponseCode(apiResult.getCode());
            } else {
                entry.setResponseCode(CommonConstants.HTTP_CODE_SUCCESS);
            }
            return result;
        } catch (BusinessException ex) {
            entry.setSuccess(CommonConstants.AUDIT_FAILED);
            entry.setResponseCode(ex.getCode());
            entry.setErrorMessage(truncate(ex.getMessage(), CommonConstants.MAX_AUDIT_ERROR_LENGTH));
            throw ex;
        } catch (Throwable ex) {
            entry.setSuccess(CommonConstants.AUDIT_FAILED);
            entry.setResponseCode(CommonConstants.HTTP_CODE_INTERNAL_ERROR);
            entry.setErrorMessage(truncate(ex.getMessage(), CommonConstants.MAX_AUDIT_ERROR_LENGTH));

            // Skip doomed async DB insert when database is already unreachable
            if (AuditLogService.isDatabaseUnavailable(ex)) {
                skipAuditPersistence = true;
                log.warn(
                        "Skipped async audit log dispatch because database is unavailable [module={}, action={}, reason={}]",
                        auditOperation.module(),
                        auditOperation.action(),
                        AuditLogService.extractRootCauseSummary(ex)
                );
            }
            throw ex;
        } finally {

            // Populate orgId fallback in case context was set inside handler, then dispatch asynchronously
            if (entry.getOrgId() == null) {
                OrgContext.ContextData afterOrg = OrgContext.getOrNull();
                if (afterOrg != null) {
                    entry.setOrgId(afterOrg.getOrgId());
                    entry.setOrgMemberId(afterOrg.getMemberId());
                }
            }
            if (!skipAuditPersistence) {
                long costMs = Math.max(0L, (System.nanoTime() - startNanos) / CommonConstants.NANOS_PER_MILLI);
                entry.setCostMs(costMs);
                auditLogService.saveAsync(entry);
            }
        }
    }

    /**
     * Resolve target Java method from AOP join point signature.
     */
    private Method resolveMethod(ProceedingJoinPoint joinPoint) {
        if (joinPoint.getSignature() instanceof MethodSignature methodSignature) {
            return methodSignature.getMethod();
        }
        return null;
    }

    /**
     * Extract contractId parameter when unambiguously present in controller arguments.
     */
    private Long extractContractId(ProceedingJoinPoint joinPoint, String moduleName) {
        if (!(joinPoint.getSignature() instanceof MethodSignature sig)) {
            return null;
        }
        String[] names = sig.getParameterNames();
        Object[] args = joinPoint.getArgs();
        if (names == null || args == null) {
            return null;
        }
        for (int i = 0; i < Math.min(names.length, args.length); i++) {
            if ("contractId".equals(names[i]) && args[i] instanceof Long val) {
                return val;
            }
            if ("id".equals(names[i]) && "CONTRACT".equalsIgnoreCase(moduleName) && args[i] instanceof Long val) {
                return val;
            }
        }
        return null;
    }

    /**
     * Serialize method parameters into bounded JSON while recursively masking sensitive keys.
     */
    private String buildMaskedParamsJson(ProceedingJoinPoint joinPoint) {
        if (!(joinPoint.getSignature() instanceof MethodSignature sig)) {
            return null;
        }
        String[] names = sig.getParameterNames();
        Object[] args = joinPoint.getArgs();
        if (names == null || args == null || args.length == 0) {
            return null;
        }

        Map<String, Object> captured = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(names.length, args.length); i++) {
            Object arg = args[i];
            if (arg == null
                    || arg instanceof ServletRequest
                    || arg instanceof ServletResponse
                    || arg instanceof BindingResult
                    || arg instanceof MultipartFile
                    || arg instanceof MultipartFile[]) {
                continue;
            }
            String key = names[i];
            if (isSensitiveKey(key)) {
                captured.put(key, MASKED_VALUE);
            } else {
                captured.put(key, convertAndMask(arg));
            }
        }
        if (captured.isEmpty()) {
            return null;
        }

        try {
            return truncate(objectMapper.writeValueAsString(captured), MAX_PARAMS_LENGTH);
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * Convert an argument object to generic map/list/scalar structures and mask sensitive fields.
     */
    @SuppressWarnings("unchecked")
    private Object convertAndMask(Object arg) {
        try {
            if (arg instanceof CharSequence || arg instanceof Number || arg instanceof Boolean) {
                return arg;
            }
            Object converted = objectMapper.convertValue(arg, Object.class);
            return maskRecursively(converted);
        } catch (Exception ex) {
            return arg.getClass().getSimpleName();
        }
    }

    /**
     * Recursively redact sensitive key values inside nested maps and lists.
     */
    private Object maskRecursively(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> sanitized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = entry.getKey() != null ? entry.getKey().toString() : "";
                if (isSensitiveKey(key)) {
                    sanitized.put(key, MASKED_VALUE);
                } else {
                    sanitized.put(key, maskRecursively(entry.getValue()));
                }
            }
            return sanitized;
        }
        if (node instanceof List<?> list) {
            List<Object> sanitized = new ArrayList<>(list.size());
            for (Object item : list) {
                sanitized.add(maskRecursively(item));
            }
            return sanitized;
        }
        return node;
    }

    /**
     * Check whether a parameter or field name should be masked in audit logs.
     */
    private boolean isSensitiveKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return false;
        }
        String normalized = rawKey.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        if (SENSITIVE_KEYS.contains(normalized)) {
            return true;
        }
        return normalized.contains("password")
                || normalized.contains("secret")
                || normalized.contains("token")
                || normalized.contains("idcard")
                || normalized.contains("phone");
    }

    /**
     * Resolve current HttpServletRequest from Spring RequestContextHolder.
     */
    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    /**
     * Truncate text to fit audit_log column limits.
     */
    private String truncate(String message, int maxLength) {
        if (message == null) {
            return null;
        }
        if (message.length() > maxLength) {
            return message.substring(0, maxLength);
        }
        return message;
    }
}
