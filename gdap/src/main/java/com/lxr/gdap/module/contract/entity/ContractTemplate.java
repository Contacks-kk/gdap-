package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization-scoped or personal contract template header entity mapped to contract_template.
 */
@Data
@TableName("contract_template")
public class ContractTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String scopeType;
    private Long orgId;
    private Long ownerUserId;
    private String templateCode;
    private String templateName;
    private String category;
    private Integer latestVersionNo;
    private Integer status;
    private Long createdByMemberId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
