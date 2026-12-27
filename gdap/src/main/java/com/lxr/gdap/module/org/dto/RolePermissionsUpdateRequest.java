package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * Request payload for replacing permission bindings of an organization custom role.
 */
@Data
public class RolePermissionsUpdateRequest {

    @NotNull(message = "permissionIds is required")
    private List<Long> permissionIds;
}
