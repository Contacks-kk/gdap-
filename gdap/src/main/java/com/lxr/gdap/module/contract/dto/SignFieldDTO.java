package com.lxr.gdap.module.contract.dto;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Normalized rectangle field coordinate defined on a template PDF page (top-left origin, 0..1 ratios).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonAutoDetect(
        fieldVisibility = JsonAutoDetect.Visibility.ANY,
        getterVisibility = JsonAutoDetect.Visibility.NONE,
        isGetterVisibility = JsonAutoDetect.Visibility.NONE,
        setterVisibility = JsonAutoDetect.Visibility.NONE
)
public class SignFieldDTO {

    private String fieldId;
    private String fieldType;
    private String label;
    private Integer page;
    @JsonProperty("xRatio")
    private Double xRatio;
    @JsonProperty("yRatio")
    private Double yRatio;
    @JsonProperty("wRatio")
    private Double wRatio;
    @JsonProperty("hRatio")
    private Double hRatio;
    private Boolean required;

    /**
     * Validate normalized coordinate bounds, supported field type, and page range against the target PDF.
     */
    public void validate(int totalPages) {
        String normalizedType = fieldType == null ? "" : fieldType.trim().toUpperCase();
        boolean validType = ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN.equals(normalizedType)
                || ContractWorkflowConstants.SIGN_FIELD_COMPANY_SEAL.equals(normalizedType)
                || ContractWorkflowConstants.SIGN_FIELD_PARTY_A.equals(normalizedType)
                || ContractWorkflowConstants.SIGN_FIELD_PARTY_B.equals(normalizedType);
        if (!validType) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported sign field type: " + fieldType);
        }

        if (page == null || page < 1 || page > totalPages) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "Sign field page out of range: " + page + " (totalPages=" + totalPages + ")"
            );
        }

        if (xRatio == null || yRatio == null || wRatio == null || hRatio == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Sign field coordinates must not be null");
        }

        if (Double.isNaN(xRatio) || Double.isNaN(yRatio) || Double.isNaN(wRatio) || Double.isNaN(hRatio)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Sign field coordinates must be valid numbers");
        }

        if (xRatio < 0D || yRatio < 0D || wRatio <= 0.01D || hRatio <= 0.01D) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Sign field rectangle size is invalid");
        }

        if (xRatio + wRatio > 1.001D || yRatio + hRatio > 1.001D) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Sign field rectangle exceeds page boundaries");
        }
    }
}
