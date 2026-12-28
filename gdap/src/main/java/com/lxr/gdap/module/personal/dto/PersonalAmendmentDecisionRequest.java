package com.lxr.gdap.module.personal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for accepting or rejecting a personal contract amendment or termination proposal.
 */
@Data
public class PersonalAmendmentDecisionRequest {

    @NotBlank(message = "请选择确认结果（ACCEPTED 或 REJECTED）")
    private String decision;

    private String signatureImageBase64;

    @Size(max = 500, message = "处理备注不能超过500字")
    private String comment;
}
