package com.lxr.gdap.blockchain;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Output receipt returned after anchoring contract evidence onto the blockchain.
 */
@Data
@Builder
public class AnchorResult {

    private String evidenceId;
    private String txHash;
    private Long blockNumber;
    private String blockHash;
    private String contractAddress;
    private String chainMode;
    private String networkName;
    private Integer groupId;
    private String chainStatus;
    private Long pureChainMs;
    private String rawReceipt;
    private LocalDateTime anchoredAt;
}
