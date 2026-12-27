package com.lxr.gdap.module.blockchain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Anti-tampering verification record entity mapped to verify_record.
 */
@Data
@TableName("verify_record")
public class VerifyRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private String verifyTargetType;
    private Long contractId;
    private Long templateVersionId;
    private Long blockchainRecordId;
    private Long verifierUserId;
    private String verifySource;
    private String uploadedFileName;
    private String uploadedFileHash;
    private String expectedFileHash;
    private String verifyResult;
    private String chainMode;
    private Long pureVerifyMs;
    private Long totalApiMs;
    private String detailMessage;
    private String clientIp;
    private LocalDateTime verifiedAt;
}
