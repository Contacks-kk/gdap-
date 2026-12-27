package com.lxr.gdap.common.api;

import lombok.Getter;

/**
 * Standard API response status codes.
 */
@Getter
public enum ResultCode {

    SUCCESS(200, "Success"),
    BAD_REQUEST(400, "Invalid request parameters"),
    UNAUTHORIZED(401, "Unauthorized or token expired"),
    FORBIDDEN(403, "Access denied"),
    NOT_FOUND(404, "Resource not found"),
    CONFLICT(409, "Resource state conflict"),
    ORG_CONTEXT_REQUIRED(4001, "Organization context header X-Org-Id is required"),
    INVITATION_INVALID(4002, "Invitation token is invalid, expired, revoked, or exhausted"),
    ORG_ACCESS_REVOKED(4031, "Organization membership is inactive or access has been revoked"),
    PERMISSION_DENIED(4032, "Missing required organization permission"),
    CONTRACT_IMMUTABLE(4091, "Anchored final contract version is immutable"),
    SIGN_ORDER_VIOLATION(4092, "Signing sequence constraint violated"),
    DEFAULT_ORG_INVALID(4093, "Selected default organization is not an active membership"),
    AMENDMENT_CONFLICT(4094, "Contract amendment conflict or invalid contract state"),
    CHAIN_ERROR(5021, "Blockchain gateway invocation failed"),
    INTERNAL_ERROR(500, "Internal server error");

    private final int code;
    private final String message;

    /**
     * Construct a result code enum entry.
     */
    ResultCode(int code, String message) {
        this.code    = code;
        this.message = message;
    }
}
