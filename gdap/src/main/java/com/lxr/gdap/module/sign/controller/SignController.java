package com.lxr.gdap.module.sign.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.util.RequestMetaUtils;
import com.lxr.gdap.module.sign.dto.SealExecuteRequest;
import com.lxr.gdap.module.sign.dto.SignExecuteRequest;
import com.lxr.gdap.module.sign.dto.SignExecuteResponse;
import com.lxr.gdap.module.sign.dto.SignRejectRequest;
import com.lxr.gdap.module.sign.entity.SignRecord;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.service.SignService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for enterprise-seal-first sealing, employee signing, and task rejection endpoints.
 */
@Tag(name = "Signing", description = "Enterprise seal stamping and sequential electronic signing endpoints")
@RestController
@RequestMapping("/api/sign")
public class SignController {

    private final SignService signService;

    /**
     * Construct signing controller.
     */
    public SignController(SignService signService) {
        this.signService = signService;
    }

    /**
     * List org-scoped tasks assigned to current user plus PENDING SEAL_STAMP tasks for seal holders.
     */
    @Operation(summary = "List my signing and sealing tasks")
    @RequireOrgPerm
    @GetMapping("/tasks/my")
    public Result<List<SignTask>> listMyTasks(@RequestParam(required = false) String taskStatus) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(signService.listMyTasks(user.getUserId(), taskStatus));
    }

    /**
     * Execute an enterprise electronic seal stamping task (original contract or amendment).
     */
    @Operation(summary = "Stamp organization seal on pending SEAL_STAMP task")
    @RequireOrgPerm(PermissionConstants.SEAL_COMPANY_STAMP)
    @AuditOperation(module = "SIGN", action = "EXECUTE_SEAL")
    @PostMapping("/tasks/{taskId}/seal")
    public Result<SignExecuteResponse> executeSeal(
            @PathVariable Long taskId,
            @RequestBody(required = false) SealExecuteRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        SealExecuteRequest safeReq = request != null ? request : new SealExecuteRequest();
        SignExecuteResponse response = signService.executeSeal(
                taskId,
                safeReq,
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        );
        return Result.ok(response);
    }

    /**
     * Execute an active employee signing task; final signer atomically anchors the contract on chain.
     */
    @Operation(summary = "Execute electronic signature on assigned task")
    @RequireOrgPerm
    @AuditOperation(module = "SIGN", action = "EXECUTE_SIGN")
    @PostMapping("/tasks/{taskId}/sign")
    public Result<SignExecuteResponse> executeSign(
            @PathVariable Long taskId,
            @RequestBody(required = false) SignExecuteRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        SignExecuteRequest safeReq = request != null ? request : new SignExecuteRequest();
        SignExecuteResponse response = signService.executeSign(
                taskId,
                safeReq,
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        );
        return Result.ok(response);
    }

    /**
     * Reject an active signing or sealing task with a reason.
     */
    @Operation(summary = "Reject assigned signing or sealing task")
    @RequireOrgPerm
    @AuditOperation(module = "SIGN", action = "REJECT_SIGN")
    @PostMapping("/tasks/{taskId}/reject")
    public Result<Void> rejectSign(
            @PathVariable Long taskId,
            @Valid @RequestBody SignRejectRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        signService.rejectSign(
                taskId,
                request.getReason(),
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        );
        return Result.ok();
    }

    /**
     * List all signing execution records belonging to a readable contract.
     */
    @Operation(summary = "List contract signing records")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/contracts/{contractId}/records")
    public Result<List<SignRecord>> listContractRecords(@PathVariable Long contractId) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(signService.listContractSignRecords(contractId, user.getUserId()));
    }
}
