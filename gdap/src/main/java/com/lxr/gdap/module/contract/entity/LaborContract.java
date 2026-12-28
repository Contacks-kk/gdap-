package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Multi-tenant labor contract entity mapped to labor_contract.
 */
@Data
@TableName("labor_contract")
public class LaborContract {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String scopeType;
    private Long orgId;
    private String contractNo;
    private String title;
    private Long templateId;
    private Long templateVersionId;
    private String templateVersionHash;
    private String signFieldsJson;
    private Long batchId;
    private Long initiatorMemberId;
    private Long initiatorId;
    private Long employeeMemberId;
    private Long employeeUserId;
    private String contractType;
    private String status;
    private Integer currentVersionNo;
    private Long effectiveVersionId;
    private String latestEvidenceId;
    private String chainStatus;
    private String finalFileHash;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
