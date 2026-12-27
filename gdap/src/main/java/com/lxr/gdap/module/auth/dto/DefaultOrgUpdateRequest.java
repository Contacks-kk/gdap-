package com.lxr.gdap.module.auth.dto;

import lombok.Data;

/**
 * Request payload to update or clear the user's default organization preference.
 */
@Data
public class DefaultOrgUpdateRequest {

    private Long orgId;
}
