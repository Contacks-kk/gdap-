package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Result returned after an authenticated user accepts an organization or join-and-sign invitation.
 */
@Data
@Builder
public class InvitationAcceptResponse {

    private Long orgId;
    private Long memberId;
    private String memberStatus;
    private Long contractId;
    private String redirectPath;
}
