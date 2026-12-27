package com.lxr.gdap.module.auth.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Set;

/**
 * Resolved organization membership, roles, and effective permissions for the current X-Org-Id.
 */
@Data
@Builder
public class CurrentContextResponse {

    private Long orgId;
    private String orgName;
    private boolean orgEnabled;
    private Long memberId;
    private Long deptId;
    private String memberStatus;
    private Set<String> roleCodes;
    private List<String> roleNames;
    private Set<String> permissions;
}
