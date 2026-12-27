package com.lxr.gdap.module.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request payload for creating a new enterprise organization tenant.
 */
@Data
public class OrganizationCreateRequest {

    @NotBlank(message = "orgName is required")
    @Size(max = 128, message = "orgName length must not exceed 128")
    private String orgName;

    @NotBlank(message = "unifiedSocialCreditCode is required")
    @Size(max = 32, message = "unifiedSocialCreditCode length must not exceed 32")
    private String unifiedSocialCreditCode;

    @NotBlank(message = "legalRepresentative is required")
    @Size(max = 64, message = "legalRepresentative length must not exceed 64")
    private String legalRepresentative;

    @Size(max = 32, message = "contactPhone length must not exceed 32")
    private String contactPhone;

    @Size(max = 128, message = "contactEmail length must not exceed 128")
    private String contactEmail;

    @Size(max = 255, message = "address length must not exceed 255")
    private String address;
}
