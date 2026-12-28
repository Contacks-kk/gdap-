package com.lxr.gdap.module.auth.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.SecurityConstants;
import com.lxr.gdap.module.auth.dto.CurrentContextResponse;
import com.lxr.gdap.module.auth.dto.DefaultOrgUpdateRequest;
import com.lxr.gdap.module.auth.dto.DefaultWorkspaceUpdateRequest;
import com.lxr.gdap.module.auth.dto.LoginRequest;
import com.lxr.gdap.module.auth.dto.LoginResponse;
import com.lxr.gdap.module.auth.dto.MyOrgsResponse;
import com.lxr.gdap.module.auth.dto.RegisterRequest;
import com.lxr.gdap.module.auth.dto.UserProfileResponse;
import com.lxr.gdap.module.auth.service.AuthService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for global authentication, session lifecycle, and organization context endpoints.
 */
@Tag(name = "Auth", description = "Global login, registration, logout, profile, and workspace context endpoints")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    /**
     * Construct authentication controller.
     */
    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * Authenticate with username and password to receive a global JWT and organization lists.
     */
    @Operation(summary = "User login")
    @AuditOperation(module = "AUTH", action = "LOGIN")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    /**
     * Register a new universal natural-person account.
     */
    @Operation(summary = "Register global user account")
    @AuditOperation(module = "AUTH", action = "REGISTER")
    @PostMapping("/register")
    public Result<UserProfileResponse> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok(authService.register(request));
    }

    /**
     * Invalidate current JWT access token via blacklist.
     */
    @Operation(summary = "Logout and revoke current JWT token")
    @AuditOperation(module = "AUTH", action = "LOGOUT")
    @PostMapping("/logout")
    public Result<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    ) {
        authService.logout(authorization);
        return Result.ok();
    }

    /**
     * Retrieve global profile information of the currently authenticated user.
     */
    @Operation(summary = "Get current authenticated user profile")
    @GetMapping("/me")
    public Result<UserProfileResponse> me() {
        LoginUser current = SecurityUtils.requireCurrentUser();
        return Result.ok(authService.getProfile(current.getUserId()));
    }

    /**
     * Upload and update the authenticated user's profile avatar image.
     */
    @Operation(summary = "Upload my avatar image")
    @AuditOperation(module = "AUTH", action = "UPDATE_AVATAR")
    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<UserProfileResponse> uploadAvatar(@RequestParam("file") MultipartFile file) {
        LoginUser current = SecurityUtils.requireCurrentUser();
        return Result.ok(authService.updateAvatar(current.getUserId(), file));
    }

    /**
     * Retrieve active and historical organizations for the authenticated user.
     */
    @Operation(summary = "List my active and historical organizations")
    @GetMapping("/my-orgs")
    public Result<MyOrgsResponse> myOrgs() {
        LoginUser current = SecurityUtils.requireCurrentUser();
        return Result.ok(authService.getMyOrgs(current.getUserId()));
    }

    /**
     * Update or clear the user's preferred default organization.
     */
    @Operation(summary = "Update default organization preference")
    @AuditOperation(module = "AUTH", action = "UPDATE_DEFAULT_ORG")
    @PutMapping("/default-org")
    public Result<MyOrgsResponse> updateDefaultOrg(@RequestBody DefaultOrgUpdateRequest request) {
        LoginUser current = SecurityUtils.requireCurrentUser();
        Long orgId = request != null ? request.getOrgId() : null;
        return Result.ok(authService.updateDefaultOrg(current.getUserId(), orgId));
    }

    /**
     * Update default login workspace preference (PERSONAL or ORG with optional defaultOrgId).
     */
    @Operation(summary = "Update default workspace preference")
    @AuditOperation(module = "AUTH", action = "UPDATE_DEFAULT_WORKSPACE")
    @PutMapping("/default-workspace")
    public Result<MyOrgsResponse> updateDefaultWorkspace(@RequestBody DefaultWorkspaceUpdateRequest request) {
        LoginUser current = SecurityUtils.requireCurrentUser();
        String workspaceType = request != null ? request.getWorkspaceType() : null;
        Long defaultOrgId = request != null ? request.getDefaultOrgId() : null;
        return Result.ok(authService.updateDefaultWorkspace(current.getUserId(), workspaceType, defaultOrgId));
    }

    /**
     * Retrieve resolved membership, roles, and permissions for the current X-Org-Id header.
     */
    @Operation(summary = "Get current organization RBAC context")
    @GetMapping("/current-context")
    public Result<CurrentContextResponse> currentContext(
            @RequestHeader(value = SecurityConstants.HEADER_ORG_ID, required = false) String orgIdHeader
    ) {
        LoginUser current = SecurityUtils.requireCurrentUser();
        return Result.ok(authService.getCurrentContext(current.getUserId(), orgIdHeader));
    }
}
