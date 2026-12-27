package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Summary representation of a user's active or historical organization membership.
 */
@Data
@Builder
public class OrgSummaryDTO {

    private Long orgId;
    private String orgName;
    private String logoUrl;
    private String unifiedSocialCreditCode;
    private Integer orgStatus;
    private Long memberId;
    private Long deptId;
    private String deptName;
    private String employeeNo;
    private String memberStatus;
    private Set<String> roleCodes;
    private List<String> roleNames;
    private Boolean isDefault;
    private Long pendingSignCount;
    private LocalDateTime joinedAt;
    private LocalDateTime leftAt;
}
