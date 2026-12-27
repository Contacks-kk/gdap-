package com.lxr.gdap.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Universal natural-person registration request payload.
 */
@Data
public class RegisterRequest {

    @NotBlank(message = "username is required")
    @Size(min = 3, max = 64, message = "username length must be 3-64")
    private String username;

    @NotBlank(message = "password is required")
    @Size(min = 6, max = 64, message = "password length must be 6-64")
    private String password;

    @NotBlank(message = "realName is required")
    @Size(max = 64, message = "realName length must not exceed 64")
    private String realName;

    @Size(max = 32, message = "phone length must not exceed 32")
    private String phone;

    @Size(max = 128, message = "email length must not exceed 128")
    private String email;
}
