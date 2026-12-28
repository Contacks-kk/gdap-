package com.lxr.gdap.module.contract.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.contract.dto.BatchLaunchRequest;
import com.lxr.gdap.module.contract.dto.BatchLaunchResponse;
import com.lxr.gdap.module.contract.dto.ContractCreateRequest;
import com.lxr.gdap.module.contract.dto.ContractDetailResponse;
import com.lxr.gdap.module.contract.dto.ContractHistoryItem;
import com.lxr.gdap.module.contract.dto.ContractOriginalSummaryDTO;
import com.lxr.gdap.module.contract.dto.ContractSignerPairDTO;
import com.lxr.gdap.module.contract.dto.ContractTimelineResponse;
import com.lxr.gdap.module.contract.dto.OriginalParticipantDTO;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.entity.SignBatch;
import com.lxr.gdap.module.contract.service.ContractService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for tenant-isolated labor contracts, batch launches, timeline, and historical archive access.
 */
@Tag(name = "Contracts", description = "Labor contract lifecycle, batch launch, timeline, and archive endpoints")
@RestController
@RequestMapping("/api/contracts")
public class ContractController {

    private final ContractService contractService;

    /**
     * Construct labor contract controller.
     */
    public ContractController(ContractService contractService) {
        this.contractService = contractService;
    }

    /**
     * Create a new draft labor contract bound to a published template version.
     */
    @Operation(summary = "Create draft labor contract")
    @RequireOrgPerm(PermissionConstants.CONTRACT_LAUNCH)
    @AuditOperation(module = "CONTRACT", action = "CREATE_CONTRACT")
    @PostMapping
    public Result<ContractDetailResponse> createContract(@Valid @RequestBody ContractCreateRequest request) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.createContract(request, operator));
    }

    /**
     * Create a signing batch generating one independent labor contract per employee.
     */
    @Operation(summary = "Batch launch labor contracts")
    @RequireOrgPerm(PermissionConstants.CONTRACT_LAUNCH)
    @AuditOperation(module = "CONTRACT", action = "BATCH_LAUNCH_CONTRACTS")
    @PostMapping("/batch-launch")
    public Result<BatchLaunchResponse> batchLaunch(@Valid @RequestBody BatchLaunchRequest request) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.batchLaunch(request, operator));
    }

    /**
     * Paginate batch launches strictly scoped to the active organization.
     */
    @Operation(summary = "List contract signing batches")
    @RequireOrgPerm(PermissionConstants.CONTRACT_VIEW_ALL)
    @GetMapping("/batches")
    public Result<PageResult<SignBatch>> pageBatches(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        return Result.ok(contractService.pageBatches(pageNum, pageSize));
    }

    /**
     * List personal contracts (including LEFT historical members) paired with bound template snapshots.
     */
    @Operation(summary = "List my contract history inside current organization")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/my-history")
    public Result<PageResult<ContractHistoryItem>> myHistory(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.pageMyHistory(status, pageNum, pageSize, user.getUserId()));
    }

    /**
     * Paginate labor contracts scoped to organization and restricted to self-contracts without contract:view_all.
     */
    @Operation(summary = "List labor contracts")
    @RequireOrgPerm
    @GetMapping
    public Result<PageResult<LaborContract>> pageContracts(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.pageContracts(status, keyword, pageNum, pageSize, user.getUserId()));
    }

    /**
     * List unified contract originals aggregated for manager oversight or personal participation.
     */
    @Operation(summary = "List unified contract originals")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/originals")
    public Result<List<ContractOriginalSummaryDTO>> listContractOriginals(
            @RequestParam(required = false) String keyword
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.listContractOriginals(keyword, user.getUserId()));
    }

    /**
     * List employee contract instances belonging to a specific contract original.
     */
    @Operation(summary = "List participants for a contract original")
    @RequireOrgPerm(PermissionConstants.CONTRACT_VIEW_ALL)
    @GetMapping("/originals/{templateId}/participants")
    public Result<List<OriginalParticipantDTO>> listOriginalParticipants(
            @PathVariable Long templateId
    ) {
        return Result.ok(contractService.listOriginalParticipants(templateId));
    }

    /**
     * Paginate deduplicated signer-template pairs scoped to active organization and caller visibility.
     */
    @Operation(summary = "List aggregated signer-template pairs")
    @RequireOrgPerm
    @GetMapping("/signer-pairs")
    public Result<PageResult<ContractSignerPairDTO>> listSignerPairs(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long templateId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.listSignerPairs(keyword, status, templateId, user.getUserId(), pageNum, pageSize));
    }

    /**
     * Retrieve full contract detail (LEFT historical members permitted solely on their own contracts).
     */
    @Operation(summary = "Get labor contract detail")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/{id}")
    public Result<ContractDetailResponse> getContractDetail(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.getContractDetail(id, user.getUserId()));
    }

    /**
     * Retrieve full version lineage, amendments, bound template snapshot, and chain history for a contract.
     */
    @Operation(summary = "Get contract version and chain timeline")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/{id}/timeline")
    public Result<ContractTimelineResponse> getContractTimeline(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.getContractTimeline(id, user.getUserId()));
    }

    /**
     * Submit a draft contract to PENDING_SEAL creating order-1 SEAL_STAMP and order-2 WAITING EMPLOYEE_SIGN tasks.
     */
    @Operation(summary = "Submit draft contract for enterprise sealing")
    @RequireOrgPerm(PermissionConstants.CONTRACT_LAUNCH)
    @AuditOperation(module = "CONTRACT", action = "SUBMIT_FOR_SIGNING")
    @PostMapping("/{id}/submit")
    public Result<ContractDetailResponse> submitForSigning(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.submitForSigning(id, user.getUserId()));
    }

    /**
     * Revoke an unanchored contract; rejects ON_CHAIN, SIGNED, or FINAL_SIGNED contracts.
     */
    @Operation(summary = "Revoke unanchored contract")
    @RequireOrgPerm(PermissionConstants.CONTRACT_REVOKE)
    @AuditOperation(module = "CONTRACT", action = "REVOKE_CONTRACT")
    @DeleteMapping("/{id}")
    public Result<Void> revokeContract(@PathVariable Long id) {
        contractService.revokeContract(id);
        return Result.ok();
    }

    /**
     * List all immutable PDF versions of a readable contract.
     */
    @Operation(summary = "List contract versions")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/{id}/versions")
    public Result<List<ContractVersion>> listVersions(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(contractService.listVersions(id, user.getUserId()));
    }

    /**
     * Download persisted PDF bytes of a specific version of a readable contract.
     */
    @Operation(summary = "Download contract version PDF")
    @RequireOrgPerm(allowHistoricalRead = true)
    @GetMapping("/{id}/versions/{versionNo}/download")
    public ResponseEntity<byte[]> downloadVersion(
            @PathVariable Long id,
            @PathVariable Integer versionNo
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        byte[] pdfBytes = contractService.downloadVersionPdf(id, versionNo, user.getUserId());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename("contract_" + id + "_v" + versionNo + ".pdf").build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }
}
