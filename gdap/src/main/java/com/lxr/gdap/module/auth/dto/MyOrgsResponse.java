package com.lxr.gdap.module.auth.dto;

import com.lxr.gdap.module.org.dto.OrgSummaryDTO;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Response payload listing a user's active and historical organizations with default resolution.
 */
@Data
@Builder
public class MyOrgsResponse {

    private List<OrgSummaryDTO> activeOrgs;
    private List<OrgSummaryDTO> historicalOrgs;
    private Long defaultOrgId;
    private String defaultWorkspaceType;
    private Long resolvedOrgId;
    private String resolvedWorkspaceType;
}
