package com.lxr.gdap.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Strongly-typed configuration properties under the gdap prefix.
 */
@Data
@Component
@ConfigurationProperties(prefix = "gdap")
public class GdapProperties {

    private Storage storage = new Storage();
    private Jwt jwt = new Jwt();
    private Redis redis = new Redis();
    private Blockchain blockchain = new Blockchain();
    private Pdf pdf = new Pdf();

    /**
     * File storage mode, local disk fallback directory, S3 settings, and document conversion properties.
     */
    @Data
    public static class Storage {
        private String mode = "local";
        private String baseDir = "./data/storage";
        private String sofficePath = "";
        private long convertTimeoutSeconds = 30L;
        private S3 s3 = new S3();
    }

    /**
     * S3-compatible object storage properties (Garage, COS, OSS, MinIO).
     */
    @Data
    public static class S3 {
        private String endpoint = "";
        private String region = "garage";
        private String accessKey = "";
        private String secretKey = "";
        private String privateBucket = "gdap-private";
        private String publicBucket = "gdap-public";
        private String publicBaseUrl = "";
        private boolean forcePathStyle = true;
    }

    /**
     * JWT authentication properties.
     */
    @Data
    public static class Jwt {
        private String issuer = "gdap-auth";
        private String secret = "";
        private long expirationSeconds = 7200L;
    }

    /**
     * Redis toggle, Stream notification queue, and TTL settings.
     */
    @Data
    public static class Redis {
        private boolean enabled = false;
        private String keyPrefix = "gdap";
        private long dashboardTtlSeconds = 60L;
        private long verifyLockSeconds = 5L;
        private boolean streamEnabled = true;
        private String notifyStreamKey = "stream:notifications";
        private String notifyConsumerGroup = "gdap-notify-group";
        private long notifyStreamMaxLen = 10000L;
    }

    /**
     * Blockchain gateway properties.
     */
    @Data
    public static class Blockchain {
        private String mode = "local";
        private String networkName = "FISCO-BCOS-2.x";
        private int groupId = 1;
        private Fisco fisco = new Fisco();
    }

    /**
     * FISCO BCOS 2.x connection settings.
     */
    @Data
    public static class Fisco {
        private String peers = "127.0.0.1:20200";
        private String certPath = "conf";
        private String accountPemPath = "";
        private String contractAddress = "";
        private boolean useSmCrypto = false;
    }

    /**
     * PDF generation and CJK font rendering properties.
     */
    @Data
    public static class Pdf {
        private String cjkFontPath = "";
    }
}
