package com.lxr.gdap.common.exception;

import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * Global REST exception handler mapping exceptions to unified Result payloads.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Handle domain business exceptions and map structured result codes to matching HTTP status codes.
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException ex) {
        // Resolve semantic HTTP status from structured domain error code
        HttpStatus status = resolveHttpStatus(ex.getCode());
        log.warn("Business exception [code={}, httpStatus={}]: {}", ex.getCode(), status.value(), ex.getMessage());

        // Return unified Result JSON payload with explicit JSON content type
        return ResponseEntity
                .status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Result.fail(ex.getCode(), ex.getMessage()));
    }

    /**
     * Handle Bean Validation errors on request bodies.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleValidationException(MethodArgumentNotValidException ex) {
        String details = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("; "));
        return Result.fail(ResultCode.BAD_REQUEST, details);
    }

    /**
     * Handle constraint violations on query or path parameters.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleConstraintViolation(ConstraintViolationException ex) {
        return Result.fail(ResultCode.BAD_REQUEST, ex.getMessage());
    }

    /**
     * Handle authentication failures.
     */
    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleAuthenticationException(AuthenticationException ex) {
        return Result.fail(ResultCode.UNAUTHORIZED, ex.getMessage());
    }

    /**
     * Handle authorization failures.
     */
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleAccessDeniedException(AccessDeniedException ex) {
        return Result.fail(ResultCode.FORBIDDEN, "Insufficient role permissions");
    }

    /**
     * Handle unexpected runtime exceptions.
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleGenericException(Exception ex) {
        log.error("Unhandled system exception", ex);
        return Result.fail(ResultCode.INTERNAL_ERROR, "System busy, please retry later");
    }

    /**
     * Format a single validation field error into a concise string.
     */
    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }

    /**
     * Map structured domain ResultCode values to corresponding HTTP status codes.
     */
    private HttpStatus resolveHttpStatus(int code) {
        // Map standard platform result codes explicitly
        if (code == ResultCode.BAD_REQUEST.getCode()
                || code == ResultCode.ORG_CONTEXT_REQUIRED.getCode()
                || code == ResultCode.INVITATION_INVALID.getCode()) {
            return HttpStatus.BAD_REQUEST;
        }
        if (code == ResultCode.UNAUTHORIZED.getCode()) {
            return HttpStatus.UNAUTHORIZED;
        }
        if (code == ResultCode.FORBIDDEN.getCode()
                || code == ResultCode.ORG_ACCESS_REVOKED.getCode()
                || code == ResultCode.PERMISSION_DENIED.getCode()) {
            return HttpStatus.FORBIDDEN;
        }
        if (code == ResultCode.NOT_FOUND.getCode()) {
            return HttpStatus.NOT_FOUND;
        }
        if (code == ResultCode.CONFLICT.getCode()
                || code == ResultCode.CONTRACT_IMMUTABLE.getCode()
                || code == ResultCode.SIGN_ORDER_VIOLATION.getCode()
                || code == ResultCode.DEFAULT_ORG_INVALID.getCode()
                || code == ResultCode.AMENDMENT_CONFLICT.getCode()) {
            return HttpStatus.CONFLICT;
        }
        if (code == ResultCode.CHAIN_ERROR.getCode()) {
            return HttpStatus.BAD_GATEWAY;
        }
        if (code == ResultCode.INTERNAL_ERROR.getCode()) {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }

        // Support direct 4xx/5xx HTTP status codes passed into BusinessException
        HttpStatus directStatus = HttpStatus.resolve(code);
        if (directStatus != null && (directStatus.is4xxClientError() || directStatus.is5xxServerError())) {
            return directStatus;
        }

        // Map custom 4-digit domain codes into semantic 4xx/5xx fallbacks
        if (code >= CommonConstants.DOMAIN_CLIENT_ERROR_MIN && code < CommonConstants.DOMAIN_CLIENT_ERROR_MAX) {
            return HttpStatus.BAD_REQUEST;
        }
        if (code >= CommonConstants.DOMAIN_CLIENT_ERROR_MAX && code < CommonConstants.DOMAIN_SERVER_ERROR_MAX) {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }

        return HttpStatus.BAD_REQUEST;
    }
}
