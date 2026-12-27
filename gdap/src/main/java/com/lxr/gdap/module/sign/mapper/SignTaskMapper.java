package com.lxr.gdap.module.sign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxr.gdap.module.sign.entity.SignTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Mapper interface for sign_task with RBAC permission lookup queries.
 */
@Mapper
public interface SignTaskMapper extends BaseMapper<SignTask> {

    /**
     * Find user IDs of active organization members holding the specified permission code.
     */
    @Select("""
            SELECT DISTINCT om.user_id
            FROM org_member om
            JOIN org_member_role omr ON omr.member_id = om.id AND omr.org_id = om.org_id
            JOIN sys_role sr ON sr.id = omr.role_id AND sr.status = 1
            JOIN sys_role_permission srp ON srp.role_id = sr.id
            JOIN sys_permission sp ON sp.id = srp.permission_id
            WHERE om.org_id = #{orgId}
              AND om.member_status = 'ACTIVE'
              AND sp.perm_code = #{permCode}
            """)
    List<Long> findActiveUserIdsByPermission(@Param("orgId") Long orgId, @Param("permCode") String permCode);
}
