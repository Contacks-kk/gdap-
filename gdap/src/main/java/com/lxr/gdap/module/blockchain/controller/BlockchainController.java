package com.lxr.gdap.module.blockchain.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for tenant-scoped blockchain anchoring, evidence query, and append-only chain history endpoints.
 */
@Tag(name = "Blockchain Evidence", description = "FISCO BCOS / Local evidence anchoring and query endpoints")
@RestController
@RequestMapping("/api/blockchain")
public class BlockchainController {

    private final BlockchainEvidenceService blockchainEvidenceService;

    /**
     * Construct blockchain evidence controller.
     */
    public BlockchainController(BlockchainEvidenceService blockchainEvidenceService) {
        this.blockchainEvidenceService = blockchainEvidenceService;
    }

    /**
     * Manually anchor a finalized contract version onto the configured blockchain gateway.
     */
    @Operation(summary = "Anchor final signed contract version on chain")
    @RequireOrgPerm(PermissionConstants.CONTRACT_LAUNCH)
    @AuditOperation(module = "BLOCKCHAIN", action = "ANCHOR_EVIDENCE")
    @PostMapping("/contracts/{contractId}/anchor")
    public Result<EvidenceAnchorResponse> anchorContract(@PathVariable Long contractId) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(blockchainEvidenceService.anchorFinalVersion(contractId, user.getUserId()));
    }

    /**
     * Query latest blockchain evidence record associated with a contract ID.
     */
    @Operation(summary = "Get latest blockchain evidence for a contract")
    @RequireOrgPerm(PermissionConstants.EVIDENCE_VIEW)
    @GetMapping("/contracts/{contractId}/evidence")
    public Result<BlockchainRecord> getContractEvidence(@PathVariable Long contractId) {
        return Result.ok(blockchainEvidenceService.getEvidenceByContractId(contractId));
    }

    /**
     * Query full append-only confirmed blockchain evidence history for a contract ID.
     */
    @Operation(summary = "Get append-only blockchain evidence history for a contract")
    @RequireOrgPerm(PermissionConstants.EVIDENCE_VIEW)
    @GetMapping("/contracts/{contractId}/history")
    public Result<List<BlockchainRecord>> getContractChainHistory(@PathVariable Long contractId) {
        return Result.ok(blockchainEvidenceService.getContractChainHistory(contractId));
    }

    /**
     * Paginate blockchain anchoring records scoped to the active organization.
     */
    @Operation(summary = "List blockchain evidence records for active organization")
    @RequireOrgPerm(PermissionConstants.EVIDENCE_VIEW)
    @GetMapping("/records")
    public Result<PageResult<BlockchainRecord>> pageRecords(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        return Result.ok(blockchainEvidenceService.pageBlockchainRecords(pageNum, pageSize));
    }
}
