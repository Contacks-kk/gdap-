package com.lxr.gdap.module.contract.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable snapshot metadata describing the exact template version bound to a labor contract.
 */
@Data
@Builder
public class TemplateSnapshotInfo {

    private Long templateId;
    private String templateCode;
    private String templateName;
    private Long templateVersionId;
    private Integer versionNo;
    private String templateFileName;
    private String templateFileHash;
    private String publishStatus;
    private String chainStatus;
    private String chainEvidenceId;
    private LocalDateTime publishedAt;
}
