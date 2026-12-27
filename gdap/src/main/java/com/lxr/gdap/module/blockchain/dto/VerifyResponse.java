package com.lxr.gdap.module.blockchain.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Response payload returned by file integrity and on-chain evidence verification APIs.
 */
@Data
@Builder
public class VerifyResponse {

    private Long verifyRecordId;
    private Long orgId;
    private String verifyTargetType;
    private Long contractId;
    private String contractNo;
    private Long templateVersionId;
    private String evidenceId;
    private Integer versionNo;
    private String prevEvidenceId;
    private String templateHash;
    private String chainTemplateHash;
    private String chainPrevEvidenceId;
    private String verifyResult;
    private String uploadedFileName;
    private String uploadedFileHash;
    private String expectedFileHash;
    private String chainFileHash;
    private String chainMode;
    private String txHash;
    private Long blockNumber;
    private Long pureVerifyMs;
    private Long totalApiMs;
    private String detailMessage;
    private LocalDateTime verifiedAt;
}
