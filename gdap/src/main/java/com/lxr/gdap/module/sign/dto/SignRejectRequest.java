package com.lxr.gdap.module.sign.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for rejecting a signing task.
 */
@Data
public class SignRejectRequest {

    @NotBlank(message = "reason is required")
    private String reason;
}
