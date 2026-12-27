package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Ordered signer participant item within a contract creation request.
 */
@Data
public class ContractSignerItem {

    private Long orgMemberId;

    private Long userId;

    private Long sealId;

    @NotBlank(message = "signerRole is required")
    private String signerRole;

    @NotBlank(message = "signerName is required")
    private String signerName;

    private String signerPhone;

    @NotNull(message = "signOrder is required")
    @Min(value = 1, message = "signOrder must be >= 1")
    private Integer signOrder;

    private LocalDateTime signDeadline;
}
