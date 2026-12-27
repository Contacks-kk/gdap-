package com.lxr.gdap.module.sign.dto;

import lombok.Data;

/**
 * Request payload for executing a sequential contract signing task.
 */
@Data
public class SignExecuteRequest {

    private String signType;
    private String signatureImageBase64;
    private Integer stampPage;
    private Double stampX;
    private Double stampY;
    private String signComment;
    private Boolean autoAnchorOnFinal;
}
