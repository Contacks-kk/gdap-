package com.lxr.gdap.module.sign.dto;

import lombok.Data;

/**
 * Request payload for executing an enterprise seal stamping task.
 */
@Data
public class SealExecuteRequest {

    private Long sealId;
    private Integer stampPage;
    private Double stampX;
    private Double stampY;
    private String comment;
}
