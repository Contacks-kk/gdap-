package com.lxr.gdap.common.exception;

import com.lxr.gdap.common.api.ResultCode;
import lombok.Getter;

/**
 * Domain business exception carrying structured API status code.
 */
@Getter
public class BusinessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int code;

    /**
     * Create a business exception from a ResultCode.
     */
    public BusinessException(ResultCode resultCode) {
        super(resultCode.getMessage());
        this.code = resultCode.getCode();
    }

    /**
     * Create a business exception with a custom error detail message.
     */
    public BusinessException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }

    /**
     * Create a business exception with a custom error message and underlying cause.
     */
    public BusinessException(ResultCode resultCode, String message, Throwable cause) {
        super(message, cause);
        this.code = resultCode.getCode();
    }

    /**
     * Create a business exception with explicit code and message.
     */
    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }
}
