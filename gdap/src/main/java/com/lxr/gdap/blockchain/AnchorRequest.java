package com.lxr.gdap.blockchain;

import lombok.Builder;
import lombok.Data;

/**
 * Input payload for anchoring a contract, amendment, or template version digest onto the blockchain.
 */
@Data
@Builder
public class AnchorRequest {

    private Long orgId;
    private String bizType;
    private Long contractId;
    private String contractNo;
    private Long versionId;
    private Integer versionNo;
    private String templateCode;
    private Integer templateVersionNo;
    private String templateHash;
    private String recordType;
    private String prevEvidenceId;
    private String fileHash;
    private String signerSummary;
}
