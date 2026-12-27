package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * Request payload for replacing role assignments of an organization member.
 */
@Data
public class MemberRolesUpdateRequest {

    @NotEmpty(message = "roleIds must not be empty")
    private List<Long> roleIds;
}
