package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Multi-role assignment entity for an organization member.
 */
@Data
@TableName("org_member_role")
public class OrgMemberRole {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private Long memberId;
    private Long roleId;
    private Long assignedByMemberId;
    private LocalDateTime createdAt;
}
