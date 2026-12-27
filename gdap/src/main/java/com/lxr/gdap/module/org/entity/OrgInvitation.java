package com.lxr.gdap.module.org.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization join and contract signing invitation entity mapped to org_invitation.
 */
@Data
@TableName("org_invitation")
public class OrgInvitation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private String inviteToken;
    private String inviteType;
    private Long presetRoleId;
    private Long presetDeptId;
    private Long targetContractId;
    private String bindPhone;
    private Integer requireApproval;
    private Integer maxUses;
    private Integer usedCount;
    private LocalDateTime expireAt;
    private String status;
    private String remark;
    private Long createdByMemberId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
