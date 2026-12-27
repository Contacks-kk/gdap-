package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Platform preset and organization custom role entity mapped to sys_role.
 */
@Data
@TableName("sys_role")
public class SysRole {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private String roleCode;
    private String roleName;
    private String description;
    private Integer isSystem;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
