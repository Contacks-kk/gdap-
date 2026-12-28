package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization or personal electronic seal / handwritten signature entity mapped to org_seal.
 */
@Data
@TableName("org_seal")
public class OrgSeal {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String scopeType;
    private Long orgId;
    private Long ownerUserId;
    private String sealName;
    private String sealType;
    private String sourceType;
    private String imagePath;
    private Long custodianMemberId;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
