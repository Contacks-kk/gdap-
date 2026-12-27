package com.lxr.gdap.storage;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;

/**
 * Utility helpers for building, parsing, and validating s3://bucket/key storage references.
 */
public final class StorageUriUtils {

    public static final String S3_SCHEME = "s3://";

    /**
     * Prevent instantiation of utility class.
     */
    private StorageUriUtils() {
    }

    /**
     * Return true when the persisted storage reference points to an S3 object URI.
     */
    public static boolean isS3Uri(String storageRef) {
        return storageRef != null && storageRef.startsWith(S3_SCHEME);
    }

    /**
     * Build a canonical s3://bucket/key URI string after normalizing the object key.
     */
    public static String buildS3Uri(String bucket, String objectKey) {
        String normalizedBucket = bucket == null ? "" : bucket.trim();
        String normalizedKey = normalizeKey(objectKey);
        if (normalizedBucket.isEmpty() || normalizedKey.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Bucket and object key must not be empty");
        }
        return S3_SCHEME + normalizedBucket + "/" + normalizedKey;
    }

    /**
     * Parse an s3://bucket/key URI into bucket and object key components.
     */
    public static S3Location parseS3Uri(String uri) {
        if (!isS3Uri(uri)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid S3 URI: " + uri);
        }
        String remainder = uri.substring(S3_SCHEME.length());
        int slashIdx = remainder.indexOf('/');
        if (slashIdx <= 0 || slashIdx >= remainder.length() - 1) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Malformed S3 URI: " + uri);
        }
        String bucket = remainder.substring(0, slashIdx).trim();
        String key = normalizeKey(remainder.substring(slashIdx + 1));
        if (bucket.isEmpty() || key.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Malformed S3 URI components: " + uri);
        }
        return new S3Location(bucket, key);
    }

    /**
     * Normalize an object key to forward slashes and reject traversal segments.
     */
    public static String normalizeKey(String rawKey) {
        if (rawKey == null) {
            return "";
        }
        String cleaned = rawKey.trim().replace('\\', '/');
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isEmpty() || cleaned.contains("..") || cleaned.contains("//")) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Illegal object storage key");
        }
        return cleaned;
    }

    /**
     * Extract the trailing file name from either an S3 URI or a local filesystem path.
     */
    public static String extractFileName(String storageRef) {
        if (storageRef == null || storageRef.isBlank()) {
            return "";
        }
        String normalized = storageRef.trim().replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash >= normalized.length() - 1) {
            return normalized;
        }
        return normalized.substring(lastSlash + 1);
    }

    /**
     * Parsed bucket and object key pair for an S3 object URI.
     */
    public record S3Location(String bucket, String key) {
    }
}
