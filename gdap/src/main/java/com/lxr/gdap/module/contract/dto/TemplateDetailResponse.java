package com.lxr.gdap.module.contract.dto;

import com.lxr.gdap.module.contract.entity.ContractTemplate;
import com.lxr.gdap.module.contract.entity.ContractTemplateVersion;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Aggregated detail view of a contract template header and its visible versions.
 */
@Data
@Builder
public class TemplateDetailResponse {

    private ContractTemplate template;
    private ContractTemplateVersion latestVersion;
    private List<ContractTemplateVersion> versions;
}
