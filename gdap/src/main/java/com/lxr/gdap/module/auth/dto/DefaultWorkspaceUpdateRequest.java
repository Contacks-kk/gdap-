package com.lxr.gdap.module.auth.dto;

import lombok.Data;

/**
 * Request payload for updating default login workspace preference (PERSONAL or ORG).
 */
@Data
public class DefaultWorkspaceUpdateRequest {

    private String workspaceType;
    private Long defaultOrgId;
}
