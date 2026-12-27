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
 * Full version lineage, amendment history, template snapshot, and blockchain evidence chain for a contract.
 */
@Data
@Builder
public class ContractTimelineResponse {

    private LaborContract contract;
    private TemplateSnapshotInfo templateSnapshot;
    private List<ContractVersion> versions;
    private List<ContractAmendment> amendments;
    private List<BlockchainRecord> chainHistory;
    private List<ContractSigner> signers;
    private List<SignTask> tasks;
}
