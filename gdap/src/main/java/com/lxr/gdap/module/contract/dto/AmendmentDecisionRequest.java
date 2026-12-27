package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for an employee accepting or rejecting a sealed contract amendment proposal.
 */
@Data
public class AmendmentDecisionRequest {

    @NotBlank(message = "decision is required (ACCEPTED or REJECTED)")
    private String decision;

    private String comment;

    private String signType;

    private String signatureImageBase64;

    private Integer stampPage;

    private Double stampX;

    private Double stampY;
}
