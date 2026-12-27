package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request payload for creating a department inside the active organization.
 */
@Data
public class DepartmentCreateRequest {

    private Long parentId;

    @NotBlank(message = "deptName is required")
    @Size(max = 64, message = "deptName length must not exceed 64")
    private String deptName;

    @NotBlank(message = "deptCode is required")
    @Size(max = 64, message = "deptCode length must not exceed 64")
    private String deptCode;

    @Size(max = 64, message = "leaderName length must not exceed 64")
    private String leaderName;

    private Integer sortOrder;
}
