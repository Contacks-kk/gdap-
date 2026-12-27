package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Ordered contract signer entity mapped to contract_signer.
 */
@Data
@TableName("contract_signer")
public class ContractSigner {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long contractId;
    private Long orgMemberId;
    private Long userId;
    private Long sealId;
    private String signerRole;
    private String signerName;
    private String signerPhone;
    private Integer signOrder;
    private String signStatus;
    private LocalDateTime signDeadline;
    private LocalDateTime signedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
