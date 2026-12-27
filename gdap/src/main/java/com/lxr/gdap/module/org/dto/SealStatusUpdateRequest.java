package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request payload for enabling or disabling an organization electronic seal.
 */
@Data
public class SealStatusUpdateRequest {

    @NotNull(message = "status is required")
    private Integer status;
}
