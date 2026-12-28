package com.lxr.gdap.module.auth.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Global authenticated user profile summary.
 */
@Data
@Builder
public class UserProfileResponse {

    private Long userId;
    private String username;
    private String realName;
    private String phone;
    private String email;
    private String avatarUrl;
    private Long defaultOrgId;
    private String defaultWorkspaceType;
    private Long lastActiveOrgId;
    private Integer isVerifierEnabled;
}
