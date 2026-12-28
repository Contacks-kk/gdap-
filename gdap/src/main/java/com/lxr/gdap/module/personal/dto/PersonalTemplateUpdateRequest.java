package com.lxr.gdap.module.personal.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for updating metadata or default signature boxes on a personal contract template.
 */
@Data
public class PersonalTemplateUpdateRequest {

    @Size(max = 128, message = "模板名称不能超过128字")
    private String templateName;

    @Size(max = 64, message = "模板分类不能超过64字")
    private String category;

    private String signFieldsJson;
}
