package com.lxr.gdap.module.personal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for counterparty signing of a personal C2C contract.
 */
@Data
public class PersonalSignRequest {

    @NotBlank(message = "请先手写签名后再提交签署")
    private String signatureImageBase64;

    @Size(max = 500, message = "签署备注不能超过500字")
    private String signComment;
}
