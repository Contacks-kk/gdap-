package com.lxr.gdap.module.org.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.org.dto.OrgRoleDTO;
import com.lxr.gdap.module.org.dto.RoleCreateRequest;
import com.lxr.gdap.module.org.dto.RolePermissionsUpdateRequest;
import com.lxr.gdap.module.org.entity.SysPermission;
import com.lxr.gdap.module.org.service.OrgRoleService;
import com.lxr.gdap.security.RequireOrgPerm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for fine-grained RBAC permissions and organization custom roles.
 */
@Tag(name = "Org RBAC", description = "Permission dictionary and organization role management endpoints")
@RestController
@RequestMapping("/api/org")
public class OrgRoleController {

    private final OrgRoleService orgRoleService;

    /**
     * Construct organization role controller.
     */
    public OrgRoleController(OrgRoleService orgRoleService) {
        this.orgRoleService = orgRoleService;
    }

    /**
     * List the system fine-grained permission dictionary.
     */
    @Operation(summary = "List permission dictionary")
    @RequireOrgPerm
    @GetMapping("/permissions")
    public Result<List<SysPermission>> listPermissions() {
        return Result.ok(orgRoleService.listPermissions());
    }

    /**
     * List platform preset roles and custom roles for the active organization.
     */
    @Operation(summary = "List system and organization roles")
    @RequireOrgPerm
    @GetMapping("/roles")
    public Result<List<OrgRoleDTO>> listRoles() {
        return Result.ok(orgRoleService.listRoles());
    }

    /**
     * Create a custom role scoped to the active organization.
     */
    @Operation(summary = "Create organization custom role")
    @AuditOperation(module = "ORG", action = "CREATE_ROLE")
    @RequireOrgPerm(PermissionConstants.ORG_ROLE_ASSIGN)
    @PostMapping("/roles")
    public Result<OrgRoleDTO> createRole(@Valid @RequestBody RoleCreateRequest request) {
        return Result.ok(orgRoleService.createRole(request));
    }

    /**
     * Replace permission bindings for an organization custom role.
     */
    @Operation(summary = "Update custom role permissions")
    @AuditOperation(module = "ORG", action = "UPDATE_ROLE_PERMISSIONS")
    @RequireOrgPerm(PermissionConstants.ORG_ROLE_ASSIGN)
    @PutMapping("/roles/{id}/permissions")
    public Result<OrgRoleDTO> updateRolePermissions(
            @PathVariable Long id,
            @Valid @RequestBody RolePermissionsUpdateRequest request
    ) {
        return Result.ok(orgRoleService.updateRolePermissions(id, request));
    }
}
