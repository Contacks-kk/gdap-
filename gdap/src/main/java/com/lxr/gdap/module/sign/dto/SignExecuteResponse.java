package com.lxr.gdap.module.sign.dto;

import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import lombok.Builder;
import lombok.Data;

/**
 * Response payload returned after executing a sealing or signing task.
 */
@Data
@Builder
public class SignExecuteResponse {

    private Long contractId;
    private String contractNo;
    private String contractStatus;
    private Long amendmentId;
    private Long taskId;
    private String taskType;
    private Integer versionNo;
    private String versionStage;
    private boolean finalVersion;
    private String signedFileHash;
    private EvidenceAnchorResponse anchorResponse;
}
