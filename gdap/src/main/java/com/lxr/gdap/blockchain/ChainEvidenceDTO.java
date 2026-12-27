package com.lxr.gdap.blockchain;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Evidence snapshot read back from the blockchain gateway for template, contract, or amendment verification.
 */
@Data
@Builder
public class ChainEvidenceDTO {

    private boolean exists;
    private String evidenceId;
    private Long orgId;
    private String bizType;
    private String contractNo;
    private String templateCode;
    private Integer templateVersionNo;
    private String templateHash;
    private String recordType;
    private String prevEvidenceId;
    private String fileHash;
    private Integer versionNo;
    private String signerSummary;
    private String txHash;
    private Long blockNumber;
    private String chainMode;
    private LocalDateTime anchoredAt;
}
