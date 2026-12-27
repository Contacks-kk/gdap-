package com.lxr.gdap.module.contract.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Aggregated contract original summary DTO supporting both manager oversight and personal participation views.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContractOriginalSummaryDTO {

    private Long templateId;
    private String templateCode;
    private String templateName;
    private String category;
    private Integer status;
    private String sourceType;
    private Integer latestVersionNo;
    private Long latestPublishedVersionId;
    private Integer latestPublishedVersionNo;
    private String latestPublishedHash;
    private Integer signFieldCount;
    private Boolean managerView;
    private Long totalContracts;
    private Long signedMemberCount;
    private Long pendingSealCount;
    private Long pendingSignCount;
    private Long pendingAmendmentCount;
    private Long myContractId;
    private String myContractNo;
    private String myContractStatus;
    private Integer myCurrentVersionNo;
    private Long myPendingTaskId;
    private String myPendingTaskType;
    private Long myAmendmentCount;
    private LocalDateTime latestActivityAt;
}
