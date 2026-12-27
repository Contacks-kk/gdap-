package com.lxr.gdap.module.contract.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Per-employee item inside a batch contract launch request.
 */
@Data
public class BatchLaunchItem {

    private Long employeeMemberId;

    private Long employeeUserId;

    @NotBlank(message = "employeeName is required")
    private String employeeName;

    private String employeePhone;

    private String title;

    private LocalDate effectiveDate;

    private LocalDate expireDate;

    private LocalDateTime signDeadline;

    private String remark;

    private Map<String, Object> variables;
}
