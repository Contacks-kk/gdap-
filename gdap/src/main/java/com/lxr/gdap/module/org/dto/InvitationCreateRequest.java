package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Request payload for generating a join-org or join-and-sign invitation token.
 */
@Data
public class InvitationCreateRequest {

    @NotBlank(message = "inviteType is required")
    private String inviteType;

    private Long presetRoleId;
    private Long presetDeptId;
    private Long targetContractId;

    @Size(max = 32, message = "bindPhone length must not exceed 32")
    private String bindPhone;

    private Integer requireApproval;

    @Min(value = 1, message = "maxUses must be at least 1")
    @Max(value = 1000, message = "maxUses must not exceed 1000")
    private Integer maxUses;

    @Min(value = 1, message = "expireHours must be at least 1")
    @Max(value = 720, message = "expireHours must not exceed 720")
    private Integer expireHours;

    private LocalDateTime expireAt;

    @Size(max = 255, message = "remark length must not exceed 255")
    private String remark;
}
