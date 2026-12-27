package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request payload for updating a department inside the active organization.
 */
@Data
public class DepartmentUpdateRequest {

    private Long parentId;

    @Size(max = 64, message = "deptName length must not exceed 64")
    private String deptName;

    @Size(max = 64, message = "deptCode length must not exceed 64")
    private String deptCode;

    @Size(max = 64, message = "leaderName length must not exceed 64")
    private String leaderName;

    private Integer sortOrder;
    private Integer status;
}
