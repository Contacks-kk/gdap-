package com.lxr.gdap.module.personal.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for revoking the active invitation and issuing a fresh signing link.
 */
@Data
public class PersonalInviteRegenerateRequest {

    @Size(max = 32, message = "绑定手机号长度不能超过32位")
    private String bindPhone;

    @Size(max = 64, message = "受邀人姓名提示不能超过64字")
    private String expectedNameHint;

    @Min(value = 1, message = "有效期最少为1小时")
    @Max(value = 720, message = "有效期最长为720小时")
    private Integer expireHours;
}
