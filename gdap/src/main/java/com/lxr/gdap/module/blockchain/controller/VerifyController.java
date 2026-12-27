package com.lxr.gdap.module.blockchain.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.RequestMetaUtils;
import com.lxr.gdap.module.blockchain.dto.VerifyResponse;
import com.lxr.gdap.module.blockchain.entity.VerifyRecord;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * REST controller for anti-tampering PDF hash verification and verification log history.
 */
@Slf4j
@Tag(name = "Verification", description = "Upload PDF file to verify SHA-256 against on-chain evidence")
@RestController
@RequestMapping("/api/verify")
public class VerifyController {

    private final BlockchainEvidenceService blockchainEvidenceService;

    /**
     * Construct verification controller.
     */
    public VerifyController(BlockchainEvidenceService blockchainEvidenceService) {
        this.blockchainEvidenceService = blockchainEvidenceService;
    }

    /**
     * Verify an uploaded contract PDF against confirmed on-chain evidence (authenticated users).
     */
    @Operation(summary = "Verify uploaded PDF file against on-chain evidence")
    @AuditOperation(module = "VERIFY", action = "VERIFY_FILE")
    @PostMapping(value = "/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<VerifyResponse> verifyFile(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) Long contractId,
            @RequestParam(required = false) String contractNo,
            HttpServletRequest httpRequest
    ) {
        return handleFileVerification(
                file,
                contractId,
                contractNo,
                SecurityUtils.getCurrentUserIdOrNull(),
                httpRequest
        );
    }

    /**
     * Public verification endpoint for third-party auditors verifying a PDF without login.
     */
    @Operation(summary = "Publicly verify uploaded PDF file against on-chain evidence")
    @AuditOperation(module = "VERIFY", action = "PUBLIC_VERIFY_FILE")
    @PostMapping(value = "/public/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<VerifyResponse> publicVerifyFile(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) Long contractId,
            @RequestParam(required = false) String contractNo,
            HttpServletRequest httpRequest
    ) {
        return handleFileVerification(
                file,
                contractId,
                contractNo,
                SecurityUtils.getCurrentUserIdOrNull(),
                httpRequest
        );
    }

    /**
     * Paginate historical verification records optionally filtered by contract ID.
     */
    @Operation(summary = "List verification history records")
    @GetMapping("/records")
    public Result<PageResult<VerifyRecord>> pageVerifyRecords(
            @RequestParam(required = false) Long contractId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize
    ) {
        return Result.ok(blockchainEvidenceService.pageVerifyRecords(contractId, pageNum, pageSize));
    }

    /**
     * Read uploaded file bytes and delegate verification to BlockchainEvidenceService.
     */
    private Result<VerifyResponse> handleFileVerification(
            MultipartFile file,
            Long contractId,
            String contractNo,
            Long verifierUserId,
            HttpServletRequest httpRequest
    ) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Uploaded PDF file must not be empty");
        }

        // Read uploaded PDF bytes and execute hash verification
        try {
            byte[] bytes = file.getBytes();
            VerifyResponse response = blockchainEvidenceService.verifyUploadedFile(
                    contractId,
                    contractNo,
                    file.getOriginalFilename(),
                    bytes,
                    verifierUserId,
                    RequestMetaUtils.resolveClientIp(httpRequest)
            );
            return Result.ok(response);
        } catch (IOException ex) {
            log.error("Failed to read uploaded PDF file bytes [fileName={}]", file.getOriginalFilename(), ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to read uploaded file bytes", ex);
        }
    }
}
