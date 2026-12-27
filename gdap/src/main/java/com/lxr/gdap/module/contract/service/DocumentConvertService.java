package com.lxr.gdap.module.contract.service;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.sign.service.PdfStampService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Validates uploaded contract template files by magic bytes and normalizes them into PDF bytes.
 */
@Slf4j
@Service
public class DocumentConvertService {

    private static final Set<String> PDF_EXTENSIONS = Set.of("pdf");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg");
    private static final Set<String> OFFICE_EXTENSIONS = Set.of("docx", "doc", "rtf", "odt");

    private static final List<String> SOFFICE_CANDIDATES = List.of(
            "soffice",
            "libreoffice",
            "C:\\Program Files\\LibreOffice\\program\\soffice.exe",
            "C:\\Program Files (x86)\\LibreOffice\\program\\soffice.exe",
            "/usr/bin/soffice",
            "/usr/bin/libreoffice",
            "/usr/local/bin/soffice"
    );

    private final GdapProperties properties;
    private final PdfStampService pdfStampService;

    /**
     * Construct document converter with application settings and PDF engine.
     */
    public DocumentConvertService(GdapProperties properties, PdfStampService pdfStampService) {
        this.properties      = properties;
        this.pdfStampService = pdfStampService;
    }

    /**
     * Result container holding the original file metadata and normalized PDF payload.
     */
    public record NormalizedTemplateFile(
            String originalFileName,
            String extension,
            byte[] sourceBytes,
            byte[] pdfBytes,
            int pageCount
    ) {
    }

    /**
     * Validate an uploaded template file and convert it to a normalized PDF document.
     */
    public NormalizedTemplateFile normalizeToPdf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请上传非空的合同模板文件");
        }

        String originalName = sanitizeOriginalFileName(file.getOriginalFilename());
        String ext = extractExtension(originalName);

        byte[] sourceBytes;
        try {
            sourceBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "读取上传文件失败", ex);
        }

        if (sourceBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "上传文件内容为空");
        }

        // Route by extension whitelist and verify file header magic bytes
        byte[] pdfBytes;
        if (PDF_EXTENSIONS.contains(ext)) {
            assertPdfMagic(sourceBytes);
            pdfBytes = sourceBytes;
        } else if (IMAGE_EXTENSIONS.contains(ext)) {
            assertImageMagic(ext, sourceBytes);
            pdfBytes = pdfStampService.imageToA4Pdf(sourceBytes, originalName);
        } else if (OFFICE_EXTENSIONS.contains(ext)) {
            assertOfficeMagic(ext, sourceBytes);
            pdfBytes = convertOfficeToPdf(sourceBytes, ext);
        } else {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "不支持的文件格式：." + ext + "（仅支持 PDF、PNG、JPG、JPEG、DOCX、DOC、RTF、ODT）"
            );
        }

        // Ensure normalized output is a parseable non-empty PDF
        int pageCount = pdfStampService.getPageCount(pdfBytes);
        if (pageCount <= 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "转换后的 PDF 不包含任何有效页面");
        }

        return new NormalizedTemplateFile(originalName, ext, sourceBytes, pdfBytes, pageCount);
    }

    /**
     * Convert an Office document to PDF via headless LibreOffice inside an isolated temp directory.
     */
    private byte[] convertOfficeToPdf(byte[] sourceBytes, String ext) {
        String sofficeExec = resolveSofficeExecutable();
        if (sofficeExec == null) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "当前服务器未安装 LibreOffice，暂不支持直接转换 ." + ext + " 文件。请安装 LibreOffice 或先将文件另存为 PDF 后上传"
            );
        }

        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("gdap-convert-");
            Path inputFile = tempDir.resolve("input." + ext);
            Path outDir = tempDir.resolve("out");
            Path profileDir = tempDir.resolve("profile");
            Files.createDirectories(outDir);
            Files.createDirectories(profileDir);
            Files.write(inputFile, sourceBytes);

            // Isolate LibreOffice user profile per conversion to avoid concurrent lock conflicts
            String userInstallArg = "-env:UserInstallation=" + profileDir.toUri();
            ProcessBuilder builder = new ProcessBuilder(
                    sofficeExec,
                    "--headless",
                    "--nologo",
                    "--nofirststartwizard",
                    userInstallArg,
                    "--convert-to",
                    "pdf",
                    "--outdir",
                    outDir.toString(),
                    inputFile.toString()
            );
            builder.redirectErrorStream(true);

            Process process = builder.start();
            long timeoutSeconds = properties.getStorage().getConvertTimeoutSeconds() > 0
                    ? properties.getStorage().getConvertTimeoutSeconds()
                    : 30L;
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "Word 转 PDF 超时，请稍后重试或改传 PDF");
            }

            if (process.exitValue() != 0) {
                String logOutput = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                log.warn("LibreOffice conversion failed [exit={}]: {}", process.exitValue(), logOutput);
                throw new BusinessException(ResultCode.BAD_REQUEST, "Word 文档转换 PDF 失败，请检查文件是否损坏或另存为 PDF 上传");
            }

            Path convertedPdf = outDir.resolve("input.pdf");
            if (!Files.isRegularFile(convertedPdf)) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "Word 转换完成但未生成目标 PDF 文件");
            }

            return Files.readAllBytes(convertedPdf);
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Word 文档转换被中断", ex);
        } catch (IOException ex) {
            log.error("Failed during Office-to-PDF conversion", ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Word 文档转换异常", ex);
        } finally {
            deleteDirectoryQuietly(tempDir);
        }
    }

    /**
     * Resolve configured or installed LibreOffice executable path, returning null if unavailable.
     */
    private String resolveSofficeExecutable() {
        String configured = properties.getStorage().getSofficePath();
        if (StringUtils.hasText(configured)) {
            Path customPath = Paths.get(configured.trim());
            if (Files.isRegularFile(customPath)) {
                return customPath.toAbsolutePath().toString();
            }
            log.warn("Configured gdap.storage.soffice-path not found: {}", configured);
            return null;
        }

        for (String candidate : SOFFICE_CANDIDATES) {
            if (candidate.contains("\\") || candidate.contains("/")) {
                Path candidatePath = Paths.get(candidate);
                if (Files.isRegularFile(candidatePath)) {
                    return candidatePath.toAbsolutePath().toString();
                }
                continue;
            }

            if (isExecutableOnPath(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Check whether a command name exists on the operating system PATH.
     */
    private boolean isExecutableOnPath(String commandName) {
        String pathEnv = System.getenv("PATH");
        if (!StringUtils.hasText(pathEnv)) {
            return false;
        }

        String separator = System.getProperty("path.separator", ":");
        for (String dir : pathEnv.split(java.util.regex.Pattern.quote(separator))) {
            if (!StringUtils.hasText(dir)) {
                continue;
            }
            Path unixPath = Paths.get(dir.trim(), commandName);
            if (Files.isRegularFile(unixPath)) {
                return true;
            }
            Path exePath = Paths.get(dir.trim(), commandName + ".exe");
            if (Files.isRegularFile(exePath)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verify uploaded PDF bytes begin with the standard %PDF- signature.
     */
    private void assertPdfMagic(byte[] bytes) {
        boolean valid = bytes.length >= 5
                && bytes[0] == '%'
                && bytes[1] == 'P'
                && bytes[2] == 'D'
                && bytes[3] == 'F'
                && bytes[4] == '-';
        if (!valid) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 PDF 文件");
        }
    }

    /**
     * Verify uploaded PNG or JPEG image bytes match expected header signatures.
     */
    private void assertImageMagic(String ext, byte[] bytes) {
        if ("png".equals(ext)) {
            boolean validPng = bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89
                    && bytes[1] == 0x50
                    && bytes[2] == 0x4E
                    && bytes[3] == 0x47
                    && bytes[4] == 0x0D
                    && bytes[5] == 0x0A
                    && bytes[6] == 0x1A
                    && bytes[7] == 0x0A;
            if (!validPng) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 PNG 图片");
            }
            return;
        }

        boolean validJpg = bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
        if (!validJpg) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 JPEG 图片");
        }
    }

    /**
     * Verify uploaded Office document bytes match expected container signatures.
     */
    private void assertOfficeMagic(String ext, byte[] bytes) {
        boolean isZip = bytes.length >= 4
                && bytes[0] == 0x50
                && bytes[1] == 0x4B
                && bytes[2] == 0x03
                && bytes[3] == 0x04;
        boolean isOle = bytes.length >= 8
                && (bytes[0] & 0xFF) == 0xD0
                && (bytes[1] & 0xFF) == 0xCF
                && (bytes[2] & 0xFF) == 0x11
                && (bytes[3] & 0xFF) == 0xE0;

        if ("docx".equals(ext) || "odt".equals(ext)) {
            if (!isZip) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 ." + ext + " 文档");
            }
            return;
        }

        if ("doc".equals(ext)) {
            if (!isOle && !isZip) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 .doc 文档");
            }
            return;
        }

        if ("rtf".equals(ext)) {
            String head = new String(bytes, 0, Math.min(bytes.length, 6), StandardCharsets.US_ASCII);
            if (!head.startsWith("{\\rtf")) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "文件内容不是合法的 .rtf 文档");
            }
        }
    }

    /**
     * Extract clean lowercase file extension without leading dot.
     */
    private String extractExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex >= fileName.length() - 1) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "上传文件缺少扩展名");
        }
        return fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Strip directory components from an uploaded original filename.
     */
    private String sanitizeOriginalFileName(String rawName) {
        if (!StringUtils.hasText(rawName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "上传文件名不能为空");
        }
        String normalized = rawName.replace('\\', '/');
        int slashIndex = normalized.lastIndexOf('/');
        String baseName = slashIndex >= 0 ? normalized.substring(slashIndex + 1) : normalized;
        if (!StringUtils.hasText(baseName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "上传文件名无效");
        }
        return baseName.trim();
    }

    /**
     * Best-effort recursive removal of temporary conversion workspace.
     */
    private void deleteDirectoryQuietly(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ex) {
                    log.debug("Failed to delete temp file {}: {}", path, ex.getMessage());
                }
            });
        } catch (IOException ex) {
            log.debug("Failed to walk temp dir {}: {}", directory, ex.getMessage());
        }
    }
}
