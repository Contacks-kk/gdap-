package com.lxr.gdap.storage;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;

/**
 * Magic-byte image format and size validator shared by seals, organization logos, and user avatars.
 */
public final class ImageAssetValidator {

    /**
     * Prevent instantiation of utility class.
     */
    private ImageAssetValidator() {
    }

    /**
     * Validate raw image bytes against max size and PNG/JPEG/WEBP magic headers.
     */
    public static DetectedImage validate(byte[] bytes, int maxBytes, String assetLabel) {
        if (bytes == null || bytes.length < 12) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported or corrupted " + assetLabel);
        }
        if (bytes.length > maxBytes) {
            int maxMb = Math.max(1, maxBytes / (1024 * 1024));
            throw new BusinessException(ResultCode.BAD_REQUEST, assetLabel + " must not exceed " + maxMb + "MB");
        }

        boolean isPng = (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47;
        if (isPng) {
            return new DetectedImage(".png", "image/png");
        }

        boolean isJpeg = (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
        if (isJpeg) {
            return new DetectedImage(".jpg", "image/jpeg");
        }

        boolean isWebp = bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
        if (isWebp) {
            return new DetectedImage(".webp", "image/webp");
        }

        throw new BusinessException(ResultCode.BAD_REQUEST, "Only PNG, JPEG, and WEBP images are allowed");
    }

    /**
     * Resolve MIME content type from a validated file name extension.
     */
    public static String contentTypeByFileName(String fileName) {
        if (fileName == null) {
            return "application/octet-stream";
        }
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        return "application/octet-stream";
    }

    /**
     * Validated image file extension and HTTP MIME type.
     */
    public record DetectedImage(String extension, String contentType) {
    }
}
