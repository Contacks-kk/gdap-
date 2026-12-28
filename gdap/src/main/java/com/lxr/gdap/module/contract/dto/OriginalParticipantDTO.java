package com.lxr.gdap.module.contract.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Participant row DTO representing an employee contract instance issued from a specific contract original.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OriginalParticipantDTO {

    private Long contractId;
    private String contractNo;
    private String title;
    private String contractType;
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
    private Long effectiveVersionId;
    private String finalFileHash;
    private Long amendmentCount;
    private Long pendingTaskId;
    private String pendingTaskType;
    private LocalDateTime updatedAt;
    private LocalDateTime createdAt;
}
