package com.lxr.gdap.module.sign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable sealing, signing, and rejection execution record entity mapped to sign_record.
 */
@Data
@TableName("sign_record")
public class SignRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String scopeType;
    private Long orgId;
    private Long contractId;
    private Long taskId;
    private Long signerId;
    private Long orgMemberId;
    private Long userId;
    private Long sealId;
    private Long versionId;
    private String signAction;
    private String signType;
    private String signatureImagePath;
    private Integer stampPage;
    private Double stampX;
    private Double stampY;
    private Double stampWidth;
    private Double stampHeight;
    private String signedFileHash;
    private String signComment;
    private String clientIp;
    private String userAgent;
    private LocalDateTime signedAt;
}
