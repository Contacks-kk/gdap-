package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable versioned contract template snapshot entity mapped to contract_template_version.
 */
@Data
@TableName("contract_template_version")
public class ContractTemplateVersion {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    private String scopeType;
    private Long orgId;
    private Long ownerUserId;
    private Integer versionNo;
    private String contentHtml;
    private String variablesSchema;
    private String sourceType;
    private String sourceFileName;
    private String sourceFilePath;
    private String signFieldsJson;
    private String templateFileName;
    private String templateFilePath;
    private String templateFileHash;
    private String changeSummary;
    private String publishStatus;
    private String chainStatus;
    private String chainEvidenceId;
    private Long publishedByMemberId;
    private LocalDateTime publishedAt;
    private LocalDateTime createdAt;
}
