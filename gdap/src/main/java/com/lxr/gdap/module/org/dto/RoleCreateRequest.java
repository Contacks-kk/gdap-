package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Request payload for creating an organization-scoped custom role.
 */
@Data
public class RoleCreateRequest {

    @NotBlank(message = "roleCode is required")
    @Size(max = 64, message = "roleCode length must not exceed 64")
    private String roleCode;

    @NotBlank(message = "roleName is required")
    @Size(max = 64, message = "roleName length must not exceed 64")
    private String roleName;

    @Size(max = 255, message = "description length must not exceed 255")
    private String description;

    private List<Long> permissionIds;
}
