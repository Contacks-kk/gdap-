package com.lxr.gdap.storage;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * Local filesystem implementation of FileStorageGateway enforcing baseDir containment and write-once immutability.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "gdap.storage", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalDiskStorageGateway implements FileStorageGateway {

    private static final String PUBLIC_URL_PREFIX = "/api/assets/public/";

    private final GdapProperties properties;

    /**
     * Construct local disk storage gateway backed by gdap.storage.base-dir.
     */
    public LocalDiskStorageGateway(GdapProperties properties) {
        this.properties = properties;
    }

    /**
     * Write an immutable private file guaranteeing existing files are never overwritten.
     */
    @Override
    public String putImmutablePrivate(String objectKey, byte[] bytes, String contentType) {
        String key = StorageUriUtils.normalizeKey(objectKey);
        Path targetFile = resolveWithinBase(key);
        writeFile(targetFile, bytes, true, "Immutable file already exists: ");
        return targetFile.toString();
    }

    /**
     * Write a private mutable file under gdap.storage.base-dir and return its relative object key.
     */
    @Override
    public String putPrivate(String objectKey, byte[] bytes, String contentType) {
        String key = StorageUriUtils.normalizeKey(objectKey);
        Path targetFile = resolveWithinBase(key);
        writeFile(targetFile, bytes, false, "");
        return key;
    }

    /**
     * Write a public asset under gdap.storage.base-dir and return its relative object key.
     */
    @Override
    public String putPublic(String objectKey, byte[] bytes, String contentType) {
        String key = StorageUriUtils.normalizeKey(objectKey);
        Path targetFile = resolveWithinBase(key);
        writeFile(targetFile, bytes, false, "");
        return key;
    }

    /**
     * Read required bytes from a local storage path inside baseDir.
     */
    @Override
    public byte[] readRequired(String storageRef) {
        if (!StringUtils.hasText(storageRef)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Stored file path is empty");
        }
        Path resolved = resolveExistingOrScopedPath(storageRef);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Stored file not found");
        }
        try {
            return Files.readAllBytes(resolved);
        } catch (IOException ex) {
            log.error("Failed to read local file: {}", resolved, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to read stored file", ex);
        }
    }

    /**
     * Read optional bytes from local disk returning null when missing or outside baseDir.
     */
    @Override
    public byte[] readOptional(String storageRef) {
        if (!StringUtils.hasText(storageRef)) {
            return null;
        }
        try {
            Path resolved = resolveExistingOrScopedPath(storageRef);
            if (resolved == null || !Files.isRegularFile(resolved)) {
                return null;
            }
            return Files.readAllBytes(resolved);
        } catch (IOException | RuntimeException ex) {
            log.warn("Optional local asset could not be read from {}: {}", storageRef, ex.getMessage());
            return null;
        }
    }

    /**
     * Read bytes of a public asset stored under baseDir.
     */
    @Override
    public byte[] readPublicObject(String objectKey) {
        String key = StorageUriUtils.normalizeKey(objectKey);
        return readRequired(key);
    }

    /**
     * Delete a local file quietly if present inside baseDir.
     */
    @Override
    public void deleteQuietly(String storageRef) {
        if (!StringUtils.hasText(storageRef) || StorageUriUtils.isS3Uri(storageRef)) {
            return;
        }
        try {
            Path resolved = resolveExistingOrScopedPath(storageRef);
            if (resolved != null) {
                Files.deleteIfExists(resolved);
            }
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed to clean up local file {}: {}", storageRef, ex.getMessage());
        }
    }

    /**
     * Delete a public local asset quietly if present.
     */
    @Override
    public void deletePublicQuietly(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return;
        }
        deleteQuietly(StorageUriUtils.normalizeKey(objectKey));
    }

    /**
     * Build the backend proxy URL for a public asset key.
     */
    @Override
    public String resolvePublicUrl(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return null;
        }
        return PUBLIC_URL_PREFIX + StorageUriUtils.normalizeKey(objectKey);
    }

    /**
     * Resolve a relative key inside baseDir and block directory traversal.
     */
    private Path resolveWithinBase(String relativeKey) {
        Path baseDir = baseDirPath();
        Path resolved = baseDir.resolve(relativeKey).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Illegal storage path access");
        }
        return resolved;
    }

    /**
     * Resolve an absolute or relative persisted path strictly constrained within baseDir.
     */
    private Path resolveExistingOrScopedPath(String storageRef) {
        Path baseDir = baseDirPath();
        Path rawPath = Paths.get(storageRef.trim());
        Path resolved = rawPath.isAbsolute()
                ? rawPath.toAbsolutePath().normalize()
                : baseDir.resolve(rawPath).toAbsolutePath().normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Illegal storage path access");
        }
        return resolved;
    }

    /**
     * Write raw bytes to disk with optional CREATE_NEW immutability protection.
     */
    private void writeFile(Path targetFile, byte[] bytes, boolean createNewOnly, String conflictPrefix) {
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "File payload must not be empty");
        }
        try {
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
            if (createNewOnly) {
                if (Files.exists(targetFile)) {
                    throw new BusinessException(
                            ResultCode.CONTRACT_IMMUTABLE,
                            conflictPrefix + targetFile.getFileName()
                    );
                }
                Files.write(targetFile, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return;
            }
            Files.write(targetFile, bytes);
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("Failed to persist local file: {}", targetFile, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to persist file", ex);
        }
    }

    /**
     * Compute normalized absolute storage base directory path.
     */
    private Path baseDirPath() {
        return Paths.get(properties.getStorage().getBaseDir()).toAbsolutePath().normalize();
    }
}
