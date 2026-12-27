package com.lxr.gdap.storage;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URI;

/**
 * S3-compatible object storage gateway (Garage / COS / OSS) using URLConnection client to avoid Netty conflicts.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "gdap.storage", name = "mode", havingValue = "s3")
public class S3StorageGateway implements FileStorageGateway {

    private static final String PUBLIC_URL_PREFIX = "/api/assets/public/";

    private final GdapProperties properties;
    private final LocalDiskStorageGateway localFallback;
    private S3Client s3Client;

    /**
     * Construct S3 storage gateway paired with local disk fallback for reading legacy paths.
     */
    public S3StorageGateway(GdapProperties properties) {
        this.properties    = properties;
        this.localFallback = new LocalDiskStorageGateway(properties);
    }

    /**
     * Initialize AWS SDK v2 S3Client configured with path-style addressing and Garage checksum compatibility.
     */
    @PostConstruct
    public void init() {
        GdapProperties.S3 cfg = properties.getStorage().getS3();
        if (!StringUtils.hasText(cfg.getEndpoint())
                || !StringUtils.hasText(cfg.getAccessKey())
                || !StringUtils.hasText(cfg.getSecretKey())) {
            throw new IllegalStateException(
                    "gdap.storage.s3.{endpoint,access-key,secret-key} must be configured when gdap.storage.mode=s3"
            );
        }

        // Disable default flexible checksums for full compatibility with Garage S3 API
        this.s3Client = S3Client.builder()
                .endpointOverride(URI.create(cfg.getEndpoint().trim()))
                .region(Region.of(StringUtils.hasText(cfg.getRegion()) ? cfg.getRegion().trim() : "garage"))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(cfg.getAccessKey().trim(), cfg.getSecretKey().trim())
                ))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(cfg.isForcePathStyle())
                        .build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();

        log.info(
                "S3StorageGateway initialized (endpoint={}, region={}, privateBucket={}, publicBucket={})",
                cfg.getEndpoint(),
                cfg.getRegion(),
                cfg.getPrivateBucket(),
                cfg.getPublicBucket()
        );
    }

    /**
     * Close underlying S3 client cleanly during application shutdown.
     */
    @PreDestroy
    public void shutdown() {
        if (s3Client != null) {
            s3Client.close();
        }
    }

    /**
     * Upload an immutable object to the private bucket only if the target key does not already exist.
     */
    @Override
    public String putImmutablePrivate(String objectKey, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "File payload must not be empty");
        }
        String bucket = properties.getStorage().getS3().getPrivateBucket();
        String key = StorageUriUtils.normalizeKey(objectKey);

        // Enforce write-once contract semantics prior to uploading
        if (objectExists(bucket, key)) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Immutable object already exists: " + StorageUriUtils.extractFileName(key)
            );
        }

        putBytes(bucket, key, bytes, contentType);
        return StorageUriUtils.buildS3Uri(bucket, key);
    }

    /**
     * Upload or replace an object inside the private bucket and return its canonical s3:// URI.
     */
    @Override
    public String putPrivate(String objectKey, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "File payload must not be empty");
        }
        String bucket = properties.getStorage().getS3().getPrivateBucket();
        String key = StorageUriUtils.normalizeKey(objectKey);
        putBytes(bucket, key, bytes, contentType);
        return StorageUriUtils.buildS3Uri(bucket, key);
    }

    /**
     * Upload or replace a non-sensitive asset inside the public bucket and return its normalized object key.
     */
    @Override
    public String putPublic(String objectKey, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "File payload must not be empty");
        }
        String bucket = properties.getStorage().getS3().getPublicBucket();
        String key = StorageUriUtils.normalizeKey(objectKey);
        putBytes(bucket, key, bytes, contentType);
        return key;
    }

    /**
     * Read required bytes from S3 URI or fall back to local disk for legacy stored file paths.
     */
    @Override
    public byte[] readRequired(String storageRef) {
        if (!StringUtils.hasText(storageRef)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Stored file path is empty");
        }
        if (!StorageUriUtils.isS3Uri(storageRef)) {
            return localFallback.readRequired(storageRef);
        }
        StorageUriUtils.S3Location loc = StorageUriUtils.parseS3Uri(storageRef);
        return getBytes(loc.bucket(), loc.key());
    }

    /**
     * Read optional bytes from S3 URI or legacy local disk path, returning null if missing or unreadable.
     */
    @Override
    public byte[] readOptional(String storageRef) {
        if (!StringUtils.hasText(storageRef)) {
            return null;
        }
        if (!StorageUriUtils.isS3Uri(storageRef)) {
            return localFallback.readOptional(storageRef);
        }
        try {
            StorageUriUtils.S3Location loc = StorageUriUtils.parseS3Uri(storageRef);
            return getBytes(loc.bucket(), loc.key());
        } catch (RuntimeException ex) {
            log.warn("Optional S3 asset could not be read from {}: {}", storageRef, ex.getMessage());
            return null;
        }
    }

    /**
     * Read bytes of a public asset stored in the configured public bucket.
     */
    @Override
    public byte[] readPublicObject(String objectKey) {
        String bucket = properties.getStorage().getS3().getPublicBucket();
        String key = StorageUriUtils.normalizeKey(objectKey);
        return getBytes(bucket, key);
    }

    /**
     * Delete an S3 object (or legacy local file) quietly without failing caller flow.
     */
    @Override
    public void deleteQuietly(String storageRef) {
        if (!StringUtils.hasText(storageRef)) {
            return;
        }
        if (!StorageUriUtils.isS3Uri(storageRef)) {
            localFallback.deleteQuietly(storageRef);
            return;
        }
        try {
            StorageUriUtils.S3Location loc = StorageUriUtils.parseS3Uri(storageRef);
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(loc.bucket())
                    .key(loc.key())
                    .build());
        } catch (Exception ex) {
            log.warn("Failed to clean up S3 object {}: {}", storageRef, ex.getMessage());
        }
    }

    /**
     * Delete a public object quietly from the public bucket.
     */
    @Override
    public void deletePublicQuietly(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return;
        }
        String bucket = properties.getStorage().getS3().getPublicBucket();
        deleteQuietly(StorageUriUtils.buildS3Uri(bucket, objectKey));
    }

    /**
     * Resolve external CDN/Caddy URL when configured, or fall back to backend public asset proxy path.
     */
    @Override
    public String resolvePublicUrl(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return null;
        }
        String key = StorageUriUtils.normalizeKey(objectKey);
        String baseUrl = properties.getStorage().getS3().getPublicBaseUrl();
        if (StringUtils.hasText(baseUrl)) {
            String trimmed = baseUrl.trim().replaceAll("/+$", "");
            return trimmed + "/" + key;
        }
        return PUBLIC_URL_PREFIX + key;
    }

    /**
     * Check whether an object key already exists inside the given bucket.
     */
    private boolean objectExists(String bucket, String key) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .build());
            return true;
        } catch (NoSuchKeyException ex) {
            return false;
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return false;
            }
            log.error("Failed to check S3 object existence s3://{}/{}: {}", bucket, key, ex.getMessage());
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to verify object storage state", ex);
        }
    }

    /**
     * Upload raw bytes to the target bucket and key with content type metadata.
     */
    private void putBytes(String bucket, String key, byte[] bytes, String contentType) {
        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType(StringUtils.hasText(contentType) ? contentType : "application/octet-stream")
                    .contentLength((long) bytes.length)
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(bytes));
        } catch (Exception ex) {
            log.error("Failed to upload S3 object s3://{}/{}: {}", bucket, key, ex.getMessage());
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to upload file to object storage", ex);
        }
    }

    /**
     * Download object bytes from the target bucket and key.
     */
    private byte[] getBytes(String bucket, String key) {
        try {
            ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .build()
            );
            return response.asByteArray();
        } catch (NoSuchKeyException ex) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Stored file not found in object storage");
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BusinessException(ResultCode.NOT_FOUND, "Stored file not found in object storage");
            }
            log.error("Failed to download S3 object s3://{}/{}: {}", bucket, key, ex.getMessage());
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to read file from object storage", ex);
        }
    }
}
