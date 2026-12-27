package com.lxr.gdap.module.audit.controller;

import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.audit.entity.AuditLog;
import com.lxr.gdap.module.audit.service.AuditLogService;
import com.lxr.gdap.security.RequireOrgPerm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for querying tenant-isolated audit logs.
 */
@Tag(name = "Audit Logs", description = "Tenant-isolated security and operation audit query endpoints")
@RestController
@RequestMapping("/api/audit")
public class AuditLogController {

    private final AuditLogService auditLogService;

    /**
     * Construct audit log controller.
     */
    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    /**
     * Paginate operation audit logs strictly scoped to the active organization.
     */
    @Operation(summary = "Query operation audit logs")
    @RequireOrgPerm(PermissionConstants.AUDIT_VIEW)
    @GetMapping("/logs")
    public Result<PageResult<AuditLog>> pageLogs(
            @RequestParam(required = false) String moduleName,
            @RequestParam(required = false) Long contractId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize
    ) {
        return Result.ok(auditLogService.pageLogs(moduleName, contractId, pageNum, pageSize));
    }
}
