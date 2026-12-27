package com.lxr.gdap.module.contract.dto;

import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.sign.entity.SignTask;
import lombok.Builder;
import lombok.Data;

/**
 * Aggregated response view for a contract amendment action or query.
 */
@Data
@Builder
public class AmendmentDetailResponse {

    private ContractAmendment amendment;
    private ContractVersion proposedVersion;
    private SignTask activeTask;
    private EvidenceAnchorResponse anchorResponse;
}
