package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for proposing an amendment on an already-anchored labor contract.
 */
@Data
public class AmendmentCreateRequest {

    @NotBlank(message = "reason is required")
    private String reason;

    private String diffSummaryJson;

    private String contentSummary;
}
