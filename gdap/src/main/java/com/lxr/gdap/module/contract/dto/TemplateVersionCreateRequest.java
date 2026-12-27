package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for appending a new draft version to an existing contract template.
 */
@Data
public class TemplateVersionCreateRequest {

    @NotBlank(message = "contentHtml is required")
    private String contentHtml;

    private String variablesSchema;

    private String changeSummary;
}
