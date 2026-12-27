package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable append-only contract PDF version entity mapped to contract_version.
 */
@Data
@TableName("contract_version")
public class ContractVersion {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long contractId;
    private Integer versionNo;
    private String versionType;
    private String versionStage;
    private Long parentVersionId;
    private Long amendmentId;
    private String templateVersionHash;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private String fileHash;
    /**
     * Explicit DB and JSON mapping retained as isFinal (Integer 0/1) for PostgreSQL and frontend API compatibility.
     */
    @TableField("is_final")
    @JsonProperty("isFinal")
    private Integer isFinal;
    private String chainStatus;
    private String chainEvidenceId;
    private Long createdBy;
    private LocalDateTime createdAt;
}
