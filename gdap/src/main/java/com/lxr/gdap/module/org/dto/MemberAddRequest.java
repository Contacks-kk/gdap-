package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Request payload for linking an existing global user or creating a new user as an organization member.
 */
@Data
public class MemberAddRequest {

    private Long userId;

    @Size(max = 64, message = "username length must not exceed 64")
    private String username;

    @Size(min = 6, max = 64, message = "password length must be 6-64")
    private String password;

    @Size(max = 64, message = "realName length must not exceed 64")
    private String realName;

    @Size(max = 32, message = "phone length must not exceed 32")
    private String phone;

    @Size(max = 128, message = "email length must not exceed 128")
    private String email;

    private Long deptId;

    @Size(max = 64, message = "employeeNo length must not exceed 64")
    private String employeeNo;

    private List<Long> roleIds;
}
