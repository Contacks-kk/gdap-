package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Enriched organization member view joining global user profile, department, and assigned roles.
 */
@Data
@Builder
public class OrgMemberDTO {

    private Long id;
    private Long orgId;
    private Long userId;
    private String username;
    private String realName;
    private String phone;
    private String email;
    private Long deptId;
    private String deptName;
    private String employeeNo;
    private String memberStatus;
    private List<Long> roleIds;
    private List<String> roleCodes;
    private List<String> roleNames;
    private LocalDateTime joinedAt;
    private LocalDateTime leftAt;
}
