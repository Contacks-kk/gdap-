package com.lxr.gdap.module.contract.dto;

import com.lxr.gdap.module.contract.entity.LaborContract;
import lombok.Builder;
import lombok.Data;

/**
 * Personal archived contract entry including bound immutable template snapshot metadata.
 */
@Data
@Builder
public class ContractHistoryItem {

    private LaborContract contract;
    private TemplateSnapshotInfo templateSnapshot;
}
