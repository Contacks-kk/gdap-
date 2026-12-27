package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Request payload for creating a contract template header along with initial draft version 1.
 */
@Data
public class TemplateCreateRequest {

    @NotBlank(message = "templateCode is required")
    private String templateCode;

    @NotBlank(message = "templateName is required")
    private String templateName;

    private String category;

    @NotBlank(message = "contentHtml is required")
    private String contentHtml;

    private String variablesSchema;

    private String changeSummary;
}
