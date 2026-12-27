package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for updating an organization member lifecycle status.
 */
@Data
public class MemberStatusUpdateRequest {

    @NotBlank(message = "memberStatus is required")
    private String memberStatus;
}
