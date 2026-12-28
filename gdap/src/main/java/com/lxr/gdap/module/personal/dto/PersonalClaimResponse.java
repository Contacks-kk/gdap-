package com.lxr.gdap.module.personal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response payload returned after a counterparty successfully claims a personal contract invite.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalClaimResponse {

    private Long contractId;
    private String contractNo;
    private String status;
}
