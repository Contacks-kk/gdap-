package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Management view of an organization invitation token with resolved metadata.
 */
@Data
@Builder
public class OrgInvitationDTO {

    private Long id;
    private Long orgId;
    private String inviteToken;
    private String inviteType;
    private Long presetRoleId;
    private String presetRoleName;
    private Long presetDeptId;
    private String presetDeptName;
    private Long targetContractId;
    private String targetContractNo;
    private String targetContractTitle;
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
