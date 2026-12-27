package com.lxr.gdap.common.api;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * Unified REST API response wrapper.
 */
@Data
public class Result<T> {

    private int code;
    private String message;
    private T data;
    private LocalDateTime timestamp;
    private String traceId;

    /**
     * Build a successful response with payload data.
     */
    public static <T> Result<T> ok(T data) {
        Result<T> result = new Result<>();
        result.setCode(ResultCode.SUCCESS.getCode());
        result.setMessage(ResultCode.SUCCESS.getMessage());
        result.setData(data);
        result.setTimestamp(LocalDateTime.now());
        return result;
    }

    /**
     * Build a successful response without payload data.
     */
    public static <T> Result<T> ok() {
        return ok(null);
    }

    /**
     * Build a failure response from a ResultCode enum.
     */
    public static <T> Result<T> fail(ResultCode resultCode) {
        return fail(resultCode.getCode(), resultCode.getMessage());
    }

    /**
     * Build a failure response with a custom message.
     */
    public static <T> Result<T> fail(ResultCode resultCode, String message) {
        return fail(resultCode.getCode(), message);
    }

    /**
     * Build a failure response with explicit code and message.
     */
    public static <T> Result<T> fail(int code, String message) {
        Result<T> result = new Result<>();
        result.setCode(code);
        result.setMessage(message);
        result.setTimestamp(LocalDateTime.now());
        return result;
    }
}
