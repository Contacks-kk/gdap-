package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Contract amendment proposal entity mapped to contract_amendment.
 */
@Data
@TableName("contract_amendment")
public class ContractAmendment {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String scopeType;
    private String amendmentType;
    private Long orgId;
    private Long contractId;
    private Long baseVersionId;
    private Long proposedVersionId;
    private String amendmentNo;
    private String reason;
    private String diffSummaryJson;
    private Long proposerMemberId;
    private Long targetMemberId;
    private Long targetUserId;
    private String decision;
    private String decisionComment;
    private LocalDateTime decidedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
