package com.lxr.gdap.module.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Tenant-isolated security and operation audit log entity mapped to audit_log.
 */
@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String traceId;
    private Long orgId;
    private Long orgMemberId;
    private Long userId;
    private String username;
    private String roleCode;
    private String permissionCode;
    private Long contractId;
    private String moduleName;
    private String actionName;
    private String requestMethod;
    private String requestUri;
    private String requestParams;
    private Integer responseCode;
    private Integer success;
    private Long costMs;
    private String clientIp;
    private String userAgent;
    private String errorMessage;
    private LocalDateTime createdAt;
}
