package com.lxr.gdap.module.contract.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Request payload for launching a batch of independent one-per-employee labor contracts.
 */
@Data
public class BatchLaunchRequest {

    @NotNull(message = "templateVersionId is required")
    private Long templateVersionId;

    @NotBlank(message = "title is required")
    private String title;

    private String contractType;
    private Long sealId;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private LocalDateTime signDeadline;
    private String remark;
    private Boolean autoSubmit;

    @Valid
    @NotEmpty(message = "At least one employee item is required")
    private List<BatchLaunchItem> items;
}
