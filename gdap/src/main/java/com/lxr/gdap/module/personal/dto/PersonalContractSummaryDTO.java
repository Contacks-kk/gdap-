package com.lxr.gdap.module.personal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Summary item representing a personal C2C contract in the workspace list view.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalContractSummaryDTO {

    private Long id;
    private String contractNo;
    private String title;
    private String contractType;
    private String status;
    private String chainStatus;
    private Integer currentVersionNo;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private Long initiatorId;
    private String initiatorName;
    private String initiatorAvatarUrl;
    private Long counterpartyUserId;
    private String counterpartyName;
    private String counterpartyAvatarUrl;
    private String counterpartyPhone;
    private String inviteStatus;
    private String inviteToken;
    private LocalDateTime inviteExpireAt;
    private String myRole;
    private boolean waitingForMe;
    private Long pendingAmendmentId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
