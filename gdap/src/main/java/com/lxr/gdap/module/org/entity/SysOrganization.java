package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Enterprise organization tenant entity mapped to sys_organization.
 */
@Data
@TableName("sys_organization")
public class SysOrganization {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String orgName;
    private String unifiedSocialCreditCode;
    private String legalRepresentative;
    private Long ownerUserId;
    private String contactPhone;
    private String contactEmail;
    private String address;
    private String logoObjectKey;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
