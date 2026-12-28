package com.lxr.gdap.module.personal.dto;

import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.sign.entity.SignRecord;
import com.lxr.gdap.module.sign.entity.SignTask;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Full aggregated view of a personal C2C contract including signing state, invite, and evidence.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalContractDetailResponse {

    private LaborContract contract;
    private List<ContractSigner> signers;
    private List<ContractVersion> versions;
    private List<SignTask> tasks;
    private List<SignRecord> signRecords;
    private List<ContractAmendment> amendments;
    private BlockchainRecord blockchainRecord;
    private PersonalInviteDTO activeInvite;
    private String myRole;
    private boolean canSign;
    private boolean canCancel;
    private boolean canAmend;
    private ContractAmendment pendingAmendment;
    private boolean pendingAmendmentCanDecide;
}
