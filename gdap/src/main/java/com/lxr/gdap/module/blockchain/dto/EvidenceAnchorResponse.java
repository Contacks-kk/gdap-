package com.lxr.gdap.module.blockchain.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Response payload returned after anchoring a template version, contract, or amendment onto the blockchain.
 */
@Data
@Builder
public class EvidenceAnchorResponse {

    private Long orgId;
    private String bizType;
    private Long bizId;
    private String bizCode;
    private Long contractId;
    private String contractNo;
    private Long versionId;
    private Integer versionNo;
    private Long templateVersionId;
    private String templateHash;
    private String prevEvidenceId;
    private String evidenceId;
    private String fileHash;
    private String chainMode;
    private String networkName;
    private String txHash;
    private Long blockNumber;
    private String chainStatus;
    private Long pureChainMs;
    private Long totalApiMs;
    private LocalDateTime anchoredAt;
}
