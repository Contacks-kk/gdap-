package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Sanitized public invitation preview payload that avoids leaking internal IDs or raw phone numbers.
 */
@Data
@Builder
public class InvitationPreviewResponse {

    private String orgName;
    private String inviteType;
    private String presetRoleName;
    private boolean hasContract;
    private String contractTitleMasked;
    private String bindPhoneMasked;
    private boolean requireApproval;
    private boolean valid;
    private String invalidReason;
    private LocalDateTime expireAt;
}
