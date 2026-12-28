package com.lxr.gdap.module.contract.service;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.storage.FileStorageGateway;
import com.lxr.gdap.storage.LocalDiskStorageGateway;
import com.lxr.gdap.storage.StorageUriUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

/**
 * Storage facade enforcing write-once immutable PDFs and routing assets through FileStorageGateway (local or S3).
 */
@Service
public class ContractStorageService {

    private static final String CONTRACTS_SUBDIR = "contracts";
    private static final String TEMPLATES_SUBDIR = "templates";
    private static final String SEALS_SUBDIR = "seals";
    private static final String SIGNATURES_SUBDIR = "signatures";
    private static final String LOGOS_SUBDIR = "logos";
    private static final String AVATARS_SUBDIR = "avatars";
    private static final String ORG_DIR_PREFIX = "org_";
    private static final String VERSION_FILE_PREFIX = "_v";
    private static final String PDF_EXTENSION = ".pdf";
    private static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final Pattern UNSAFE_PATH_CHAR_PATTERN = Pattern.compile("[^a-zA-Z0-9_-]");

    private final FileStorageGateway storageGateway;
    private final LocalDiskStorageGateway localCompatGateway;

    /**
     * Construct storage facade wired with active Spring FileStorageGateway bean.
     */
    @Autowired
    public ContractStorageService(GdapProperties properties, FileStorageGateway storageGateway) {
        this.storageGateway     = storageGateway;
        this.localCompatGateway = new LocalDiskStorageGateway(properties);
    }

    /**
     * Backward-compatible constructor defaulting to local disk storage for standalone unit tests.
     */
    public ContractStorageService(GdapProperties properties) {
        LocalDiskStorageGateway local = new LocalDiskStorageGateway(properties);
        this.storageGateway     = local;
        this.localCompatGateway = local;
    }

    /**
     * Persist a new contract version PDF via local disk and return its Path (legacy helper).
     */
    public Path writeImmutableVersionPdf(String contractNo, int versionNo, byte[] pdfBytes) {
        String key = buildContractPdfKey(contractNo, versionNo);
        return Paths.get(localCompatGateway.putImmutablePrivate(key, pdfBytes, PDF_CONTENT_TYPE));
    }

    /**
     * Persist a new contract version PDF immutably through the active storage gateway and return its ref/URI.
     */
    public String writeContractPdfRef(String contractNo, int versionNo, byte[] pdfBytes) {
        String key = buildContractPdfKey(contractNo, versionNo);
        return storageGateway.putImmutablePrivate(key, pdfBytes, PDF_CONTENT_TYPE);
    }

    /**
     * Persist a new published template version PDF via local disk and return its Path (legacy helper).
     */
    public Path writeImmutableTemplatePdf(Long orgId, String templateCode, int versionNo, byte[] pdfBytes) {
        String key = buildTemplatePdfKey(orgId, templateCode, versionNo);
        return Paths.get(localCompatGateway.putImmutablePrivate(key, pdfBytes, PDF_CONTENT_TYPE));
    }

    /**
     * Persist a new template version PDF immutably through the active storage gateway and return its ref/URI.
     */
    public String writeTemplatePdfRef(Long orgId, String templateCode, int versionNo, byte[] pdfBytes) {
        String key = buildTemplatePdfKey(orgId, templateCode, versionNo);
        return storageGateway.putImmutablePrivate(key, pdfBytes, PDF_CONTENT_TYPE);
    }

    /**
     * Persist a backup of the original non-PDF template upload through the active storage gateway.
     */
    public String writeTemplateSourceRef(
            Long orgId,
            String templateCode,
            int versionNo,
            String extension,
            byte[] sourceBytes
    ) {
        String safeOrgDir = ORG_DIR_PREFIX + (orgId == null ? "0" : orgId);
        String safeCode = sanitize(templateCode);
        String safeExt = sanitize(extension == null ? "bin" : extension);
        String key = TEMPLATES_SUBDIR + "/" + safeOrgDir + "/" + safeCode + "/"
                + safeCode + VERSION_FILE_PREFIX + versionNo + "_source." + safeExt;
        return storageGateway.putImmutablePrivate(key, sourceBytes, resolveSourceContentType(safeExt));
    }

    /**
     * Persist a personal template PDF under a user-scoped private path through the active storage gateway.
     */
    public String writePersonalTemplatePdfRef(Long userId, String templateCode, int versionNo, byte[] pdfBytes) {
        String safeUser = userId == null ? "0" : String.valueOf(userId);
        String safeCode = sanitize(templateCode);
        String key = TEMPLATES_SUBDIR + "/personal/" + safeUser + "/" + safeCode + "/"
                + safeCode + VERSION_FILE_PREFIX + versionNo + PDF_EXTENSION;
        return storageGateway.putImmutablePrivate(key, pdfBytes, PDF_CONTENT_TYPE);
    }

    /**
     * Persist a backup of the original non-PDF personal template upload under a user-scoped private path.
     */
    public String writePersonalTemplateSourceRef(
            Long userId,
            String templateCode,
            int versionNo,
            String extension,
            byte[] sourceBytes
    ) {
        String safeUser = userId == null ? "0" : String.valueOf(userId);
        String safeCode = sanitize(templateCode);
        String safeExt = sanitize(extension == null ? "bin" : extension);
        String key = TEMPLATES_SUBDIR + "/personal/" + safeUser + "/" + safeCode + "/"
                + safeCode + VERSION_FILE_PREFIX + versionNo + "_source." + safeExt;
        return storageGateway.putImmutablePrivate(key, sourceBytes, resolveSourceContentType(safeExt));
    }

    /**
     * Persist an organization electronic seal image into private storage and return its storage ref/URI.
     */
    public String writeSealImageRef(Long orgId, String fileName, byte[] imageBytes, String contentType) {
        String safeOrg = orgId == null ? "0" : String.valueOf(orgId);
        String key = SEALS_SUBDIR + "/" + safeOrg + "/" + fileName;
        return storageGateway.putPrivate(key, imageBytes, contentType);
    }

    /**
     * Persist a personal seal or handwritten signature image under a user-scoped private path.
     */
    public String writePersonalSealImageRef(Long userId, String fileName, byte[] imageBytes, String contentType) {
        String safeUser = userId == null ? "0" : String.valueOf(userId);
        String key = SEALS_SUBDIR + "/personal/" + safeUser + "/" + fileName;
        return storageGateway.putPrivate(key, imageBytes, contentType);
    }

    /**
     * Persist an employee handwritten signature PNG into private storage and return its storage ref/URI.
     */
    public String writeSignatureImageRef(Long orgId, String fileName, byte[] imageBytes) {
        String safeOrg = orgId == null ? "0" : String.valueOf(orgId);
        String key = SIGNATURES_SUBDIR + "/" + safeOrg + "/" + fileName;
        return storageGateway.putPrivate(key, imageBytes, "image/png");
    }

    /**
     * Persist a personal contract handwritten signature PNG under a user-scoped private path.
     */
    public String writePersonalSignatureImageRef(Long userId, String fileName, byte[] imageBytes) {
        String safeUser = userId == null ? "0" : String.valueOf(userId);
        String key = SIGNATURES_SUBDIR + "/personal/" + safeUser + "/" + fileName;
        return storageGateway.putPrivate(key, imageBytes, "image/png");
    }

    /**
     * Persist an organization logo into public storage and return its normalized object key.
     */
    public String writeOrgLogoKey(Long orgId, String fileName, byte[] imageBytes, String contentType) {
        String key = LOGOS_SUBDIR + "/" + orgId + "/" + fileName;
        return storageGateway.putPublic(key, imageBytes, contentType);
    }

    /**
     * Persist a user avatar into public storage and return its normalized object key.
     */
    public String writeUserAvatarKey(Long userId, String fileName, byte[] imageBytes, String contentType) {
        String key = AVATARS_SUBDIR + "/" + userId + "/" + fileName;
        return storageGateway.putPublic(key, imageBytes, contentType);
    }

    /**
     * Read raw PDF bytes from a stored S3 URI or legacy local path.
     */
    public byte[] readVersionPdf(String filePath) {
        return storageGateway.readRequired(filePath);
    }

    /**
     * Read optional image bytes (such as an org seal PNG) returning null when missing or unreadable.
     */
    public byte[] readOptionalBytes(String filePath) {
        return storageGateway.readOptional(filePath);
    }

    /**
     * Read a public non-sensitive asset (logo or avatar) by its object key.
     */
    public byte[] readPublicAsset(String objectKey) {
        return storageGateway.readPublicObject(objectKey);
    }

    /**
     * Remove a freshly written object reference or local file during transaction rollback.
     */
    public void deleteQuietlyIfExists(String storageRef) {
        storageGateway.deleteQuietly(storageRef);
    }

    /**
     * Remove a freshly written local file path during transaction rollback (legacy helper).
     */
    public void deleteQuietlyIfExists(Path filePath) {
        if (filePath == null) {
            return;
        }
        storageGateway.deleteQuietly(filePath.toString());
    }

    /**
     * Remove a replaced public asset object quietly.
     */
    public void deletePublicQuietly(String objectKey) {
        storageGateway.deletePublicQuietly(objectKey);
    }

    /**
     * Resolve browser-accessible URL for a public object key.
     */
    public String resolvePublicUrl(String objectKey) {
        return storageGateway.resolvePublicUrl(objectKey);
    }

    /**
     * Extract trailing filename safely from either an s3:// URI or a local filesystem path.
     */
    public String extractFileName(String storageRef) {
        return StorageUriUtils.extractFileName(storageRef);
    }

    /**
     * Build canonical private object key for an immutable contract version PDF.
     */
    private String buildContractPdfKey(String contractNo, int versionNo) {
        if (contractNo == null || contractNo.isBlank()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Contract number is required");
        }
        String safeContractNo = sanitize(contractNo);
        return CONTRACTS_SUBDIR + "/" + safeContractNo + "/"
                + safeContractNo + VERSION_FILE_PREFIX + versionNo + PDF_EXTENSION;
    }

    /**
     * Build canonical private object key for an immutable template version PDF.
     */
    private String buildTemplatePdfKey(Long orgId, String templateCode, int versionNo) {
        String safeOrgDir = ORG_DIR_PREFIX + (orgId == null ? "0" : orgId);
        String safeCode = sanitize(templateCode);
        return TEMPLATES_SUBDIR + "/" + safeOrgDir + "/" + safeCode + "/"
                + safeCode + VERSION_FILE_PREFIX + versionNo + PDF_EXTENSION;
    }

    /**
     * Resolve basic MIME type for backed-up original template files.
     */
    private String resolveSourceContentType(String ext) {
        String lower = ext.toLowerCase();
        if ("png".equals(lower)) {
            return "image/png";
        }
        if ("jpg".equals(lower) || "jpeg".equals(lower)) {
            return "image/jpeg";
        }
        if ("docx".equals(lower)) {
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        }
        if ("doc".equals(lower)) {
            return "application/msword";
        }
        return "application/octet-stream";
    }

    /**
     * Sanitize identifier for safe object key and filesystem construction.
     */
    private String sanitize(String value) {
        return UNSAFE_PATH_CHAR_PATTERN.matcher(value).replaceAll("_");
    }
}
