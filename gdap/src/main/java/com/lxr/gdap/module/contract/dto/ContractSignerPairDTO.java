package com.lxr.gdap.module.contract.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Aggregated row DTO representing one signer-template pair backed by its latest contract instance.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContractSignerPairDTO {

    private Long contractId;
    private String contractNo;
    private String title;
    private String contractType;
    private Long templateId;
    private String templateName;
    private String templateCode;
    private String category;
    private Long employeeMemberId;
    private Long employeeUserId;
    private String employeeName;
    private String employeeUsername;
    private String employeeAvatarUrl;
    private String employeeNo;
    private String deptName;
    private String status;
    private String chainStatus;
    private Integer currentVersionNo;
    private String finalFileHash;
    private Long amendmentCount;
    private Long contractCount;
    private Long iterationCount;
    private Long pendingTaskId;
    private String pendingTaskType;
    private LocalDateTime updatedAt;
    private LocalDateTime createdAt;
}
