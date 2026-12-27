package com.lxr.gdap.module.contract.dto;

import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.entity.SignBatch;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Response payload containing the created batch header and generated per-employee labor contracts.
 */
@Data
@Builder
public class BatchLaunchResponse {

    private SignBatch batch;
    private List<LaborContract> contracts;
}
