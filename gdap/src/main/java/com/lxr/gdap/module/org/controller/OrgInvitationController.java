package com.lxr.gdap.module.org.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.org.dto.InvitationAcceptResponse;
import com.lxr.gdap.module.org.dto.InvitationCreateRequest;
import com.lxr.gdap.module.org.dto.InvitationPreviewResponse;
import com.lxr.gdap.module.org.dto.OrgInvitationDTO;
import com.lxr.gdap.module.org.service.OrgInvitationService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for invitation creation, revocation, public preview, and acceptance.
 */
@Tag(name = "Invitations", description = "Organization join and join-and-sign invitation token endpoints")
@RestController
@RequestMapping("/api/invitations")
public class OrgInvitationController {

    private final OrgInvitationService invitationService;

    /**
     * Construct invitation controller.
     */
    public OrgInvitationController(OrgInvitationService invitationService) {
        this.invitationService = invitationService;
    }

    /**
     * List invitations belonging to the active organization.
     */
    @Operation(summary = "List invitations in active organization")
    @RequireOrgPerm(PermissionConstants.ORG_INVITE_CREATE)
    @GetMapping
    public Result<List<OrgInvitationDTO>> listInvitations() {
        return Result.ok(invitationService.listInvitations());
    }

    /**
     * Create a join-org or join-and-sign invitation token in the active organization.
     */
    @Operation(summary = "Create invitation token")
    @AuditOperation(module = "INVITE", action = "CREATE_INVITATION")
    @RequireOrgPerm(PermissionConstants.ORG_INVITE_CREATE)
    @PostMapping
    public Result<OrgInvitationDTO> createInvitation(@Valid @RequestBody InvitationCreateRequest request) {
        return Result.ok(invitationService.createInvitation(request));
    }

    /**
     * Revoke an invitation token in the active organization.
     */
    @Operation(summary = "Revoke invitation token")
    @AuditOperation(module = "INVITE", action = "REVOKE_INVITATION")
    @RequireOrgPerm(PermissionConstants.ORG_INVITE_CREATE)
    @DeleteMapping("/{id}")
    public Result<Void> revokeInvitation(@PathVariable Long id) {
        invitationService.revokeInvitation(id);
        return Result.ok();
    }

    /**
     * Preview sanitized metadata of an invitation token without requiring authentication.
     */
    @Operation(summary = "Public invitation preview")
    @GetMapping("/preview/{token}")
    public Result<InvitationPreviewResponse> previewInvitation(@PathVariable String token) {
        return Result.ok(invitationService.previewInvitation(token));
    }

    /**
     * Accept an invitation token for the currently authenticated global user.
     */
    @Operation(summary = "Accept invitation token")
    @AuditOperation(module = "INVITE", action = "ACCEPT_INVITATION")
    @PostMapping("/{token}/accept")
    public Result<InvitationAcceptResponse> acceptInvitation(@PathVariable String token) {
        LoginUser currentUser = SecurityUtils.requireCurrentUser();
        return Result.ok(invitationService.acceptInvitation(token, currentUser.getUserId()));
    }
}
