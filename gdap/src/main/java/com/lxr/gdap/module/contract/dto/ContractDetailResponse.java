package com.lxr.gdap.module.contract.dto;

import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.sign.entity.SignTask;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Aggregated detail view of a labor contract including signers, versions, tasks, amendments, and chain evidence.
 */
@Data
@Builder
public class ContractDetailResponse {

    private LaborContract contract;
    private TemplateSnapshotInfo templateSnapshot;
    private List<ContractSigner> signers;
    private List<ContractVersion> versions;
    private List<ContractAmendment> amendments;
    private List<SignTask> tasks;
    private BlockchainRecord blockchainRecord;
}
