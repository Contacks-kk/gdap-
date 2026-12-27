package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization membership entity linking global users to organizations.
 */
@Data
@TableName("org_member")
public class OrgMember {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private Long userId;
    private Long deptId;
    private String employeeNo;
    private String memberStatus;
    private LocalDateTime joinedAt;
    private LocalDateTime leftAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
