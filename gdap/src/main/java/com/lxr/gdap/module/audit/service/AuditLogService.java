package com.lxr.gdap.module.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.util.PageParamUtils;
import com.lxr.gdap.module.audit.entity.AuditLog;
import com.lxr.gdap.module.audit.mapper.AuditLogMapper;
import com.lxr.gdap.security.OrgContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.StringUtils;

import java.sql.SQLException;
import java.sql.SQLInvalidAuthorizationSpecException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;

/**
 * Tenant-isolated audit log persistence and query service.
 */
@Slf4j
@Service
public class AuditLogService {

    private static final int MAX_CAUSE_DEPTH = 16;
    private static final int MAX_REASON_LENGTH = 240;
    private static final String SQL_STATE_CONNECTION_PREFIX = "08";
    private static final String SQL_STATE_AUTH_PREFIX = "28";
    private static final String SQL_STATE_OPERATOR_INTERVENTION_PREFIX = "57P";

    private final AuditLogMapper auditLogMapper;

    /**
     * Construct audit log service.
     */
    public AuditLogService(AuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    /**
     * Persist an audit log entry asynchronously without blocking business requests.
     */
    @Async(CommonConstants.ASYNC_EXECUTOR_NAME)
    public void saveAsync(AuditLog auditLog) {
        try {
            auditLogMapper.insert(auditLog);
        } catch (Exception ex) {

            // Downgrade database connectivity or authentication failures to a single-line warning
            if (isDatabaseUnavailable(ex)) {
                log.warn(
                        "Skipped async audit log persistence because database is unavailable [module={}, action={}, reason={}]",
                        auditLog.getModuleName(),
                        auditLog.getActionName(),
                        extractRootCauseSummary(ex)
                );
                return;
            }

            // Preserve full stack trace for unexpected persistence errors when database is reachable
            log.warn(
                    "Failed to persist async audit log [module={}, action={}]",
                    auditLog.getModuleName(),
                    auditLog.getActionName(),
                    ex
            );
        }
    }

    /**
     * Check whether an exception chain indicates database connectivity, JDBC pool, or authentication unavailability.
     */
    public static boolean isDatabaseUnavailable(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;

        // Walk the cause chain with a depth guard to match JDBC connection and auth failures
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (isConnectivityOrAuthException(current)) {
                return true;
            }
            Throwable next = current.getCause();
            if (next == current) {
                break;
            }
            current = next;
            depth++;
        }
        return false;
    }

    /**
     * Extract a concise single-line summary from the deepest cause of an exception chain.
     */
    public static String extractRootCauseSummary(Throwable throwable) {
        if (throwable == null) {
            return "unknown";
        }

        // Locate the deepest cause without looping indefinitely on cyclic references
        Throwable root = throwable;
        int depth = 0;
        while (root.getCause() != null && root.getCause() != root && depth < MAX_CAUSE_DEPTH) {
            root = root.getCause();
            depth++;
        }

        String summary = root.getClass().getSimpleName();
        String message = root.getMessage();
        if (StringUtils.hasText(message)) {
            summary = summary + ": " + message.replace('\r', ' ').replace('\n', ' ').trim();
        }
        if (summary.length() > MAX_REASON_LENGTH) {
            return summary.substring(0, MAX_REASON_LENGTH);
        }
        return summary;
    }

    /**
     * Query audit logs strictly scoped to the active organization with optional module or contract filters.
     */
    public PageResult<AuditLog> pageLogs(String moduleName, Long contractId, long pageNum, long pageSize) {
        Long orgId = OrgContext.requireOrgId();
        LambdaQueryWrapper<AuditLog> wrapper = new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getOrgId, orgId)
                .orderByDesc(AuditLog::getCreatedAt);
        if (StringUtils.hasText(moduleName)) {
            wrapper.eq(AuditLog::getModuleName, moduleName.trim().toUpperCase());
        }
        if (contractId != null) {
            wrapper.eq(AuditLog::getContractId, contractId);
        }

        Page<AuditLog> page = auditLogMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        return PageResult.of(page);
    }

    /**
     * Evaluate whether a single throwable represents JDBC connection, transaction-open, or DB auth failure.
     */
    private static boolean isConnectivityOrAuthException(Throwable candidate) {
        if (candidate instanceof CannotCreateTransactionException
                || candidate instanceof CannotGetJdbcConnectionException
                || candidate instanceof DataAccessResourceFailureException
                || candidate instanceof SQLTransientConnectionException
                || candidate instanceof SQLNonTransientConnectionException
                || candidate instanceof SQLInvalidAuthorizationSpecException) {
            return true;
        }

        // Inspect standard SQLState classes for connection (08), authorization (28), and server shutdown (57P)
        if (candidate instanceof SQLException sqlEx) {
            String sqlState = sqlEx.getSQLState();
            if (StringUtils.hasText(sqlState)) {
                if (sqlState.startsWith(SQL_STATE_CONNECTION_PREFIX)
                        || sqlState.startsWith(SQL_STATE_AUTH_PREFIX)
                        || sqlState.startsWith(SQL_STATE_OPERATOR_INTERVENTION_PREFIX)) {
                    return true;
                }
            }
        }
        return false;
    }
}
