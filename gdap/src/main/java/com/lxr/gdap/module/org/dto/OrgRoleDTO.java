package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Role definition view including assigned permission IDs and permission codes.
 */
@Data
@Builder
public class OrgRoleDTO {

    private Long id;
    private Long orgId;
    private String roleCode;
    private String roleName;
    private String description;
    private Integer isSystem;
    private Integer status;
    private List<Long> permissionIds;
    private List<String> permissionCodes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
