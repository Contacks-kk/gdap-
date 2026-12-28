package com.lxr.gdap.module.personal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Authenticated view of a personal contract signing invitation returned to the initiator.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalInviteDTO {

    private Long id;
    private Long contractId;
    private String inviteToken;
    private String bindPhone;
    private String bindPhoneMasked;
    private String expectedNameHint;
    private Integer maxUses;
    private Integer usedCount;
    private Long claimedByUserId;
    private LocalDateTime claimedAt;
    private LocalDateTime expireAt;
    private String status;
    private LocalDateTime createdAt;
}
