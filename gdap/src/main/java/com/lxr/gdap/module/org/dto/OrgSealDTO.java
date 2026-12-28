package com.lxr.gdap.module.org.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization electronic seal summary DTO enriched with custodian display name.
 */
@Data
@Builder
public class OrgSealDTO {

    private Long id;
    private String scopeType;
    private Long orgId;
    private Long ownerUserId;
    private String sealName;
    private String sealType;
    private String sourceType;
    private String imagePath;
    private Long custodianMemberId;
    private String custodianName;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
