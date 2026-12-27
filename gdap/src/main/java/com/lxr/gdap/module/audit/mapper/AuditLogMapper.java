package com.lxr.gdap.module.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxr.gdap.module.audit.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * Mapper interface for audit_log.
 */
@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
