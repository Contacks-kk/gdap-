package com.lxr.gdap.module.contract.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Request payload for creating a draft labor contract bound to a published template version.
 */
@Data
public class ContractCreateRequest {

    @NotBlank(message = "title is required")
    private String title;

    @NotNull(message = "templateVersionId is required")
    private Long templateVersionId;

    private String contractType;
    private Long employeeMemberId;
    private Long employeeUserId;
    private String employeeName;
    private String employeePhone;
    private Long sealId;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private String contentSummary;
    private Map<String, Object> variables;
    private String remark;

    @Valid
    private List<ContractSignerItem> signers;
}
