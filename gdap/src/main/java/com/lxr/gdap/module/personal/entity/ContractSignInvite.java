package com.lxr.gdap.module.personal.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * One-time signing invitation entity for personal C2C contracts mapped to contract_sign_invite.
 */
@Data
@TableName("contract_sign_invite")
public class ContractSignInvite {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long contractId;
    private String inviteToken;
    private Long initiatorUserId;
    private Long targetSignerId;
    private String bindPhone;
    private String expectedNameHint;
    private Integer maxUses;
    private Integer usedCount;
    private Long claimedByUserId;
    private LocalDateTime claimedAt;
    private LocalDateTime expireAt;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
