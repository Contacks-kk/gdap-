package com.lxr.gdap.module.blockchain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Append-only on-chain evidence record entity mapped to blockchain_record.
 */
@Data
@TableName("blockchain_record")
public class BlockchainRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private String bizType;
    private Long bizId;
    private String bizCode;
    private Long contractId;
    private Long versionId;
    private Long templateVersionId;
    private String templateHash;
    private String prevEvidenceId;
    private Integer versionNo;
    private String evidenceId;
    private String fileHash;
    private String chainMode;
    private String networkName;
    private Integer groupId;
    private String contractAddress;
    private String txHash;
    private Long blockNumber;
    private String blockHash;
    private String chainStatus;
    private Long pureChainMs;
    private Long totalApiMs;
    private String rawReceipt;
    private Long anchoredBy;
    private LocalDateTime anchoredAt;
    private LocalDateTime createdAt;
}
