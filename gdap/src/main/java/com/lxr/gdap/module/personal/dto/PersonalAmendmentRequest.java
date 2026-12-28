package com.lxr.gdap.module.personal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for proposing an amendment or termination on a signed personal C2C contract.
 */
@Data
public class PersonalAmendmentRequest {

    @NotBlank(message = "请选择协议类型（AMENDMENT 或 TERMINATION）")
    private String amendmentType;

    @NotBlank(message = "请填写变更或解除原因")
    @Size(max = 500, message = "原因说明不能超过500字")
    private String reason;

    private String diffSummaryJson;
}
