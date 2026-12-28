package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * JSON request payload for creating an organization electronic seal from a base64 image.
 */
@Data
public class SealCreateRequest {

    @NotBlank(message = "sealName is required")
    @Size(max = 64, message = "sealName length must not exceed 64")
    private String sealName;

    @Size(max = 32, message = "sealType length must not exceed 32")
    private String sealType;

    @Size(max = 16, message = "sourceType length must not exceed 16")
    private String sourceType;

    private Long custodianMemberId;

    @NotBlank(message = "imageBase64 is required")
    private String imageBase64;
}
