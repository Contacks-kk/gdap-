package com.lxr.gdap.common.util;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Cryptographic SHA-256 digest utility for contract files and byte streams.
 */
@Slf4j
public final class Sha256Utils {

    private static final int BUFFER_SIZE = 8192;

    /**
     * Prevent instantiation of utility class.
     */
    private Sha256Utils() {
    }

    /**
     * Compute lowercase 64-character SHA-256 hex digest from raw bytes.
     */
    public static String sha256Hex(byte[] data) {
        if (data == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Hash input bytes must not be null");
        }

        // Compute digest over byte array
        MessageDigest digest = newSha256Digest();
        byte[] hashed = digest.digest(data);
        return toLowerHex(hashed);
    }

    /**
     * Compute lowercase 64-character SHA-256 hex digest from UTF-8 text.
     */
    public static String sha256Hex(String text) {
        if (text == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Hash input string must not be null");
        }
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Compute lowercase 64-character SHA-256 hex digest from an InputStream.
     */
    public static String sha256Hex(InputStream inputStream) {
        if (inputStream == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Hash input stream must not be null");
        }

        // Stream chunks through SHA-256 digest to avoid excessive heap usage
        MessageDigest digest = newSha256Digest();
        byte[] buffer = new byte[BUFFER_SIZE];
        try {
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }
            return toLowerHex(digest.digest());
        } catch (IOException ex) {
            log.error("Failed to read stream for SHA-256 calculation", ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to read stream for SHA-256", ex);
        }
    }

    /**
     * Compute lowercase 64-character SHA-256 hex digest from a persisted file path.
     */
    public static String sha256Hex(Path filePath) {
        if (filePath == null || !Files.exists(filePath)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Target file for SHA-256 does not exist");
        }

        // Read persisted file bytes after disk write to guarantee exact on-disk digest
        try (InputStream in = Files.newInputStream(filePath)) {
            return sha256Hex(in);
        } catch (IOException ex) {
            log.error("Failed to compute SHA-256 for file: {}", filePath, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to compute file SHA-256", ex);
        }
    }

    /**
     * Create a new SHA-256 MessageDigest instance.
     */
    private static MessageDigest newSha256Digest() {
        try {
            return MessageDigest.getInstance(CommonConstants.HASH_ALGORITHM_SHA256);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable in JVM", ex);
        }
    }

    /**
     * Convert digest bytes into a lowercase hexadecimal string.
     */
    private static String toLowerHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }
}
