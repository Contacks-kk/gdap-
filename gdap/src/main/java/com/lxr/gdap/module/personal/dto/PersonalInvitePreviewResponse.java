package com.lxr.gdap.module.personal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Sanitized public preview payload for a personal C2C contract invitation link.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalInvitePreviewResponse {

    private String contractTitleMasked;
    private String contractType;
    private String initiatorNameMasked;
    private String bindPhoneMasked;
    private String expectedNameHint;
    private boolean valid;
    private String invalidReason;
    private LocalDateTime expireAt;
    private String contractStatus;
}
