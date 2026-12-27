package com.lxr.gdap.module.contract.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.util.RequestMetaUtils;
import com.lxr.gdap.module.contract.dto.AmendmentCreateRequest;
import com.lxr.gdap.module.contract.dto.AmendmentDecisionRequest;
import com.lxr.gdap.module.contract.dto.AmendmentDetailResponse;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.service.ContractAmendmentService;
import com.lxr.gdap.module.sign.dto.SealExecuteRequest;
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
 * REST controller for labor contract amendment proposals, sealing, and employee consent decisions.
 */
@Tag(name = "Contract Amendments", description = "Amendment proposal, sealing, and employee confirmation endpoints")
@RestController
@RequestMapping("/api")
public class ContractAmendmentController {

    private final ContractAmendmentService amendmentService;

    /**
     * Construct contract amendment controller.
     */
    public ContractAmendmentController(ContractAmendmentService amendmentService) {
        this.amendmentService = amendmentService;
    }

    /**
     * Propose a new amendment on an ON_CHAIN labor contract.
     */
    @Operation(summary = "Create amendment proposal on ON_CHAIN contract")
    @RequireOrgPerm(PermissionConstants.CONTRACT_AMEND)
    @AuditOperation(module = "AMENDMENT", action = "CREATE_AMENDMENT")
    @PostMapping("/contracts/{id}/amendments")
    public Result<AmendmentDetailResponse> createAmendment(
            @PathVariable Long id,
            @Valid @RequestBody AmendmentCreateRequest request
    ) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        return Result.ok(amendmentService.createAmendment(id, request, operator));
    }

    /**
     * Stamp enterprise electronic seal on a PENDING_SEAL amendment proposal.
     */
    @Operation(summary = "Seal amendment proposal")
    @RequireOrgPerm(PermissionConstants.SEAL_COMPANY_STAMP)
    @AuditOperation(module = "AMENDMENT", action = "SEAL_AMENDMENT")
    @PostMapping("/amendments/{id}/seal")
    public Result<AmendmentDetailResponse> sealAmendment(
            @PathVariable Long id,
            @RequestBody(required = false) SealExecuteRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        SealExecuteRequest safeRequest = request != null ? request : new SealExecuteRequest();
        return Result.ok(amendmentService.sealAmendment(
                id,
                safeRequest,
                operator,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        ));
    }

    /**
     * Submit the target employee's ACCEPTED or REJECTED decision on a sealed amendment proposal.
     */
    @Operation(summary = "Employee decision on sealed amendment")
    @RequireOrgPerm
    @AuditOperation(module = "AMENDMENT", action = "EMPLOYEE_DECISION")
    @PostMapping("/amendments/{id}/employee-decision")
    public Result<AmendmentDetailResponse> employeeDecision(
            @PathVariable Long id,
            @Valid @RequestBody AmendmentDecisionRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        return Result.ok(amendmentService.employeeDecision(
                id,
                request,
                operator,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        ));
    }

    /**
     * List contract amendments scoped to organization and target employee unless privileged.
     */
    @Operation(summary = "List contract amendments")
    @RequireOrgPerm
    @GetMapping("/amendments")
    public Result<List<ContractAmendment>> listAmendments(
            @RequestParam(required = false) Long contractId,
            @RequestParam(required = false) String decision
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(amendmentService.listAmendments(contractId, decision, user.getUserId()));
    }

    /**
     * Get single contract amendment detail enforcing tenant and participant visibility.
     */
    @Operation(summary = "Get contract amendment detail")
    @RequireOrgPerm
    @GetMapping("/amendments/{id}")
    public Result<AmendmentDetailResponse> getAmendment(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(amendmentService.getAmendmentDetail(id, user.getUserId()));
    }
}
