package com.lxr.gdap.module.org.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.org.dto.DepartmentCreateRequest;
import com.lxr.gdap.module.org.dto.DepartmentUpdateRequest;
import com.lxr.gdap.module.org.dto.MemberAddRequest;
import com.lxr.gdap.module.org.dto.MemberRolesUpdateRequest;
import com.lxr.gdap.module.org.dto.MemberStatusUpdateRequest;
import com.lxr.gdap.module.org.dto.OrgMemberDTO;
import com.lxr.gdap.module.org.dto.OrganizationCreateRequest;
import com.lxr.gdap.module.org.entity.SysDepartment;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.service.OrgService;
import com.lxr.gdap.security.RequireOrgPerm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * REST controller for organization creation, departments, and member management.
 */
@Tag(name = "Organization", description = "Organization tenant, department, and member management endpoints")
@RestController
@RequestMapping("/api/org")
public class OrgController {

    private final OrgService orgService;

    /**
     * Construct organization controller.
     */
    public OrgController(OrgService orgService) {
        this.orgService = orgService;
    }

    /**
     * Create a new organization tenant and assign the creator as ORG_OWNER.
     */
    @Operation(summary = "Create organization")
    @AuditOperation(module = "ORG", action = "CREATE_ORGANIZATION")
    @PostMapping("/organizations")
    public Result<SysOrganization> createOrganization(@Valid @RequestBody OrganizationCreateRequest request) {
        return Result.ok(orgService.createOrganization(request));
    }

    /**
     * Upload and replace the active organization's public logo image.
     */
    @Operation(summary = "Upload organization logo")
    @AuditOperation(module = "ORG", action = "UPDATE_ORG_LOGO")
    @RequireOrgPerm(PermissionConstants.ORG_MANAGE)
    @PostMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, String>> uploadLogo(@RequestParam("file") MultipartFile file) {
        return Result.ok(orgService.updateOrgLogo(file));
    }

    /**
     * List departments in the active organization.
     */
    @Operation(summary = "List departments in active organization")
    @RequireOrgPerm
    @GetMapping("/departments")
    public Result<List<SysDepartment>> listDepartments() {
        return Result.ok(orgService.listDepartments());
    }

    /**
     * Create a department in the active organization.
     */
    @Operation(summary = "Create department in active organization")
    @AuditOperation(module = "ORG", action = "CREATE_DEPARTMENT")
    @RequireOrgPerm(PermissionConstants.ORG_MEMBER_MANAGE)
    @PostMapping("/departments")
    public Result<SysDepartment> createDepartment(@Valid @RequestBody DepartmentCreateRequest request) {
        return Result.ok(orgService.createDepartment(request));
    }

    /**
     * Update a department in the active organization.
     */
    @Operation(summary = "Update department in active organization")
    @AuditOperation(module = "ORG", action = "UPDATE_DEPARTMENT")
    @RequireOrgPerm(PermissionConstants.ORG_MEMBER_MANAGE)
    @PutMapping("/departments/{id}")
    public Result<SysDepartment> updateDepartment(
            @PathVariable Long id,
            @Valid @RequestBody DepartmentUpdateRequest request
    ) {
        return Result.ok(orgService.updateDepartment(id, request));
    }

    /**
     * List members in the active organization with optional filtering.
     */
    @Operation(summary = "List members in active organization")
    @RequireOrgPerm
    @GetMapping("/members")
    public Result<List<OrgMemberDTO>> listMembers(
            @RequestParam(required = false) String memberStatus,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) String keyword
    ) {
        return Result.ok(orgService.listMembers(memberStatus, deptId, keyword));
    }

    /**
     * Link an existing global user or create a new user account as a member of the active organization.
     */
    @Operation(summary = "Add member to active organization")
    @AuditOperation(module = "ORG", action = "ADD_MEMBER")
    @RequireOrgPerm(PermissionConstants.ORG_MEMBER_MANAGE)
    @PostMapping("/members")
    public Result<OrgMemberDTO> addMember(@Valid @RequestBody MemberAddRequest request) {
        return Result.ok(orgService.addMember(request));
    }

    /**
     * Update an organization member's lifecycle status.
     */
    @Operation(summary = "Update member status")
    @AuditOperation(module = "ORG", action = "UPDATE_MEMBER_STATUS")
    @RequireOrgPerm(PermissionConstants.ORG_MEMBER_MANAGE)
    @PutMapping("/members/{id}/status")
    public Result<OrgMemberDTO> updateMemberStatus(
            @PathVariable Long id,
            @Valid @RequestBody MemberStatusUpdateRequest request
    ) {
        return Result.ok(orgService.updateMemberStatus(id, request));
    }

    /**
     * Replace role assignments for a member inside the active organization.
     */
    @Operation(summary = "Update member roles")
    @AuditOperation(module = "ORG", action = "UPDATE_MEMBER_ROLES")
    @RequireOrgPerm(PermissionConstants.ORG_ROLE_ASSIGN)
    @PutMapping("/members/{id}/roles")
    public Result<OrgMemberDTO> updateMemberRoles(
            @PathVariable Long id,
            @Valid @RequestBody MemberRolesUpdateRequest request
    ) {
        return Result.ok(orgService.updateMemberRoles(id, request));
    }
}
