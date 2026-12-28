package com.lxr.gdap.module.auth.dto;

import com.lxr.gdap.module.org.dto.OrgSummaryDTO;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Login response carrying global JWT token, profile, and active/historical organization lists.
 */
@Data
@Builder
public class LoginResponse {

    private String accessToken;
    private String tokenType;
    private Long expiresInSeconds;
    private UserProfileResponse user;
    private Long defaultOrgId;
    private String defaultWorkspaceType;
    private Long resolvedOrgId;
    private String resolvedWorkspaceType;
    private List<OrgSummaryDTO> activeOrgs;
    private List<OrgSummaryDTO> historicalOrgs;
}
