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
    private Long orgId;
    private String sealName;
    private String sealType;
    private String imagePath;
    private Long custodianMemberId;
    private String custodianName;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
