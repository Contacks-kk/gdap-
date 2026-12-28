package com.lxr.gdap.module.personal.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Summary and detail payload for a personal reusable contract template.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalTemplateDTO {

    private Long id;
    private String templateCode;
    private String templateName;
    private String category;
    private Long versionId;
    private Integer versionNo;
    private String sourceFileName;
    private String templateFileHash;
    private String signFieldsJson;
    private Integer signFieldCount;
    private Long usageCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
