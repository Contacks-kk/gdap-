package com.lxr.gdap.module.sign.service;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Apache PDFBox 3.x service for generating contract/template/amendment PDFs and applying seals or signatures.
 */
@Slf4j
@Service
public class PdfStampService {

    private static final DateTimeFormatter STAMP_TIME_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.DATE_TIME_PATTERN);

    private static final float PAGE_MARGIN_X = 56F;
    private static final float PAGE_START_Y = 770F;
    private static final float PAGE_BOTTOM_Y = 85F;
    private static final float LINE_HEIGHT = 16F;
    private static final int MAX_LINE_UNITS = 76;
    private static final float CIRCLE_BEZIER_KAPPA = 0.55228475F;

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*}}");
    private static final Pattern HTML_BLOCK_BREAK_PATTERN =
            Pattern.compile("(?i)</?(br|p|div|li|tr|h[1-6])[^>]*>");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private static final List<String> SYSTEM_CJK_FONT_CANDIDATES = List.of(
            "C:\\Windows\\Fonts\\simhei.ttf",
            "C:\\Windows\\Fonts\\msyh.ttc",
            "C:\\Windows\\Fonts\\simsun.ttc",
            "/usr/share/fonts/truetype/noto/NotoSansSC-Regular.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
            "/usr/share/fonts/wqy-zenhei/wqy-zenhei.ttc",
            "/System/Library/Fonts/PingFang.ttc"
    );

    private final Path resolvedCjkFontPath;

    /**
     * Construct PDF stamp service with default configuration properties.
     */
    public PdfStampService() {
        this(new GdapProperties());
    }

    /**
     * Construct PDF stamp service and probe configured or system CJK font availability.
     */
    @Autowired
    public PdfStampService(GdapProperties properties) {
        String configuredPath = properties != null && properties.getPdf() != null
                ? properties.getPdf().getCjkFontPath()
                : "";
        this.resolvedCjkFontPath = resolveCjkFontPath(configuredPath);
    }

    /**
     * Replace {{variable}} placeholders inside template HTML using provided key-value map.
     */
    public String renderTemplateHtml(String contentHtml, Map<String, Object> variables) {
        if (contentHtml == null) {
            return "";
        }
        if (variables == null || variables.isEmpty()) {
            return contentHtml;
        }

        Matcher matcher = PLACEHOLDER_PATTERN.matcher(contentHtml);
        StringBuilder result = new StringBuilder(contentHtml.length());
        while (matcher.find()) {
            String key = matcher.group(1);
            Object val = variables.get(key);
            String replacement = val != null ? val.toString() : "";
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * Generate an initial A4 draft PDF with contract number, title, and concise summary text.
     */
    public byte[] generateDraftPdf(String contractNo, String title, String contentSummary) {
        return generateDraftPdf(contractNo, title, contentSummary, null);
    }

    /**
     * Generate an A4 draft contract PDF with optional template snapshot metadata and wrapped body text.
     */
    public byte[] generateDraftPdf(String contractNo, String title, String contentBody, String templateInfo) {
        List<String> lines = new ArrayList<>();
        lines.add("Contract No: " + safeString(contractNo));
        lines.add("Title: " + safeString(title));
        if (StringUtils.hasText(templateInfo)) {
            lines.add("Template Ref: " + templateInfo);
        }
        lines.add("Generated At: " + LocalDateTime.now().format(STAMP_TIME_FORMAT));
        lines.add("----------------------------------------------------------------");

        String bodyText = htmlToPlainText(contentBody);
        if (StringUtils.hasText(bodyText)) {
            lines.addAll(wrapParagraphs(bodyText));
        }

        return renderTextDocument("GDAP ELECTRONIC LABOR CONTRACT", lines);
    }

    /**
     * Generate an immutable A4 template snapshot PDF suitable for hashing and on-chain anchoring.
     */
    public byte[] generateTemplatePdf(
            String templateCode,
            String templateName,
            int versionNo,
            String contentHtml,
            String variablesSchema,
            String changeSummary
    ) {
        List<String> lines = new ArrayList<>();
        lines.add("Template Code: " + safeString(templateCode));
        lines.add("Template Name: " + safeString(templateName));
        lines.add("Version No: v" + versionNo);
        lines.add("Published At: " + LocalDateTime.now().format(STAMP_TIME_FORMAT));
        if (StringUtils.hasText(changeSummary)) {
            lines.add("Change Summary: " + changeSummary);
        }
        if (StringUtils.hasText(variablesSchema)) {
            lines.add("Variables Schema: " + variablesSchema);
        }
        lines.add("----------------------------------------------------------------");
        lines.addAll(wrapParagraphs(htmlToPlainText(contentHtml)));

        return renderTextDocument("GDAP CONTRACT TEMPLATE SNAPSHOT", lines);
    }

    /**
     * Generate an A4 contract amendment proposal PDF referencing the active base contract version.
     */
    public byte[] generateAmendmentPdf(
            String amendmentNo,
            String contractNo,
            String title,
            int baseVersionNo,
            String reason,
            String diffSummaryJson,
            String contentSummary
    ) {
        List<String> lines = new ArrayList<>();
        lines.add("Amendment No: " + safeString(amendmentNo));
        lines.add("Contract No: " + safeString(contractNo));
        lines.add("Contract Title: " + safeString(title));
        lines.add("Base Effective Version: v" + baseVersionNo);
        lines.add("Proposed At: " + LocalDateTime.now().format(STAMP_TIME_FORMAT));
        lines.add("Reason: " + safeString(reason));
        lines.add("----------------------------------------------------------------");
        if (StringUtils.hasText(diffSummaryJson)) {
            lines.add("Diff Summary:");
            lines.addAll(wrapParagraphs(diffSummaryJson));
        }
        if (StringUtils.hasText(contentSummary)) {
            lines.add("Details:");
            lines.addAll(wrapParagraphs(htmlToPlainText(contentSummary)));
        }

        return renderTextDocument("GDAP LABOR CONTRACT AMENDMENT", lines);
    }

    /**
     * Overlay an official enterprise electronic seal stamp (and optional image) onto a copy of source PDF bytes.
     */
    public byte[] stampCompanySeal(
            byte[] sourcePdfBytes,
            String orgName,
            String sealName,
            String sealType,
            int pageIndexOneBased,
            float stampX,
            float stampY,
            byte[] sealImageBytes
    ) {
        if (sourcePdfBytes == null || sourcePdfBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF bytes must not be empty");
        }

        try (PDDocument document = Loader.loadPDF(sourcePdfBytes);
             FontBundle fonts = loadFontBundle(document);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            if (document.getNumberOfPages() == 0) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF contains no pages");
            }

            // Stamp on requested page (fallback to last page if out of range)
            int targetPageIndex = Math.max(0, Math.min(pageIndexOneBased - 1, document.getNumberOfPages() - 1));
            PDPage page = document.getPage(targetPageIndex);

            float effectiveX = stampX > 0 ? stampX : 72F;
            float effectiveY = stampY > 0 ? stampY : 120F;

            try (PDPageContentStream stream = new PDPageContentStream(
                    document,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
            )) {
                Color sealRed = new Color(185, 28, 28);
                stream.setStrokingColor(sealRed);

                // Draw double-ring circular enterprise seal emblem
                float centerX = effectiveX + 42F;
                float centerY = effectiveY + 42F;
                stream.setLineWidth(2.0F);
                drawCircle(stream, centerX, centerY, 40F);
                stream.setLineWidth(0.9F);
                drawCircle(stream, centerX, centerY, 34F);

                // Embed optional custom seal image if bytes are valid
                if (sealImageBytes != null && sealImageBytes.length > 0) {
                    try {
                        PDImageXObject imageObject = PDImageXObject.createFromByteArray(document, sealImageBytes, "seal");
                        stream.drawImage(imageObject, effectiveX + 12F, effectiveY + 12F, 60F, 60F);
                    } catch (IOException | RuntimeException ex) {
                        log.warn("Failed to embed custom seal image, rendering vector stamp only: {}", ex.getMessage());
                    }
                }

                // Draw structured seal metadata box next to emblem
                stream.setLineWidth(1.2F);
                stream.addRect(effectiveX + 90F, effectiveY + 8F, 155F, 66F);
                stream.stroke();

                stream.setNonStrokingColor(new Color(153, 27, 27));
                stream.beginText();
                stream.setFont(fonts.boldFont(), 8.5F);
                stream.newLineAtOffset(effectiveX + 98F, effectiveY + 58F);
                stream.showText(toRenderableText(
                        "ENTERPRISE SEAL [" + safeString(sealType) + "]",
                        fonts.boldFont(),
                        fonts.unicodeCapable()
                ));
                stream.setFont(fonts.regularFont(), 7.5F);
                stream.newLineAtOffset(0, -13F);
                stream.showText(toRenderableText(
                        truncate(safeString(orgName), 28),
                        fonts.regularFont(),
                        fonts.unicodeCapable()
                ));
                stream.newLineAtOffset(0, -13F);
                stream.showText(toRenderableText(
                        "Seal: " + truncate(safeString(sealName), 24),
                        fonts.regularFont(),
                        fonts.unicodeCapable()
                ));
                stream.newLineAtOffset(0, -13F);
                stream.showText(toRenderableText(
                        "Time: " + LocalDateTime.now().format(STAMP_TIME_FORMAT),
                        fonts.regularFont(),
                        fonts.unicodeCapable()
                ));
                stream.endText();
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("Failed to apply enterprise seal stamp [sealName={}]", sealName, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to apply enterprise seal stamp", ex);
        }
    }

    /**
     * Overlay an electronic signature stamp box (and optional base64 PNG image) onto a copy of source PDF bytes.
     */
    public byte[] stampSignature(
            byte[] sourcePdfBytes,
            String signerName,
            String signerRole,
            int signOrder,
            int pageIndexOneBased,
            float stampX,
            float stampY,
            String signatureImageBase64
    ) {
        if (sourcePdfBytes == null || sourcePdfBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF bytes must not be empty");
        }

        try (PDDocument document = Loader.loadPDF(sourcePdfBytes);
             FontBundle fonts = loadFontBundle(document);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            if (document.getNumberOfPages() == 0) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF contains no pages");
            }

            // Resolve safe target page index
            int targetPageIndex = Math.max(0, Math.min(pageIndexOneBased - 1, document.getNumberOfPages() - 1));
            PDPage page = document.getPage(targetPageIndex);

            // Offset stamp vertically by signOrder if default coordinates collide
            float effectiveX = stampX > 0 ? stampX : CommonConstants.PDF_DEFAULT_STAMP_X;
            float effectiveY = stampY > 0 ? stampY : Math.max(80F, 240F - (signOrder * 65F));

            try (PDPageContentStream stream = new PDPageContentStream(
                    document,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
            )) {
                // Draw red bordered electronic signature box
                stream.setStrokingColor(new Color(185, 28, 28));
                stream.setLineWidth(1.5F);
                stream.addRect(effectiveX, effectiveY, 200F, 62F);
                stream.stroke();

                // Embed optional PNG/JPG signature image inside stamp box
                if (signatureImageBase64 != null && !signatureImageBase64.isBlank()) {
                    byte[] imgBytes = decodeBase64Image(signatureImageBase64);
                    if (imgBytes.length > 0) {
                        PDImageXObject imageObject = PDImageXObject.createFromByteArray(document, imgBytes, "sig");
                        stream.drawImage(imageObject, effectiveX + 132F, effectiveY + 8F, 60F, 44F);
                    }
                }

                // Render structured signing metadata text
                stream.setNonStrokingColor(new Color(153, 27, 27));
                stream.beginText();
                stream.setFont(fonts.boldFont(), 9);
                stream.newLineAtOffset(effectiveX + 8F, effectiveY + 46F);
                stream.showText(toRenderableText(
                        "SIGNED [ORDER #" + signOrder + " / " + safeString(signerRole) + "]",
                        fonts.boldFont(),
                        fonts.unicodeCapable()
                ));
                stream.setFont(fonts.regularFont(), 8);
                stream.newLineAtOffset(0, -14F);
                stream.showText(toRenderableText("Signer: " + safeString(signerName), fonts.regularFont(), fonts.unicodeCapable()));
                stream.newLineAtOffset(0, -14F);
                stream.showText(toRenderableText("Time: " + LocalDateTime.now().format(STAMP_TIME_FORMAT), fonts.regularFont(), fonts.unicodeCapable()));
                stream.endText();
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("Failed to apply PDF electronic signature stamp [signerName={}]", signerName, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to apply PDF electronic signature stamp", ex);
        }
    }

    /**
     * Indicate whether a CJK TrueType font was detected and enabled for Unicode PDF rendering.
     */
    public boolean isCjkFontAvailable() {
        return resolvedCjkFontPath != null;
    }

    /**
     * Parsed placement rectangle in visual page points (bottom-left display origin).
     */
    public record BoxPlacement(
            int page,
            float x,
            float y,
            float width,
            float height
    ) {
    }

    /**
     * Parse PDF bytes and return total page count, rejecting unreadable or corrupted payloads.
     */
    public int getPageCount(byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "PDF payload must not be empty");
        }
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            return document.getNumberOfPages();
        } catch (IOException | RuntimeException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "无法解析 PDF 文件，请检查文件是否损坏", ex);
        }
    }

    /**
     * Wrap an uploaded PNG or JPEG contract image into a single A4 PDF page using aspect-fit placement.
     */
    public byte[] imageToA4Pdf(byte[] imageBytes, String imageName) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "上传图片内容为空");
        }
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDImageXObject image = PDImageXObject.createFromByteArray(document, imageBytes, safeString(imageName));
            float margin = 24F;
            float maxW = page.getMediaBox().getWidth() - (margin * 2F);
            float maxH = page.getMediaBox().getHeight() - (margin * 2F);

            // Preserve original image aspect ratio inside A4 printable margins
            float scale = Math.min(maxW / image.getWidth(), maxH / image.getHeight());
            float drawW = image.getWidth() * scale;
            float drawH = image.getHeight() * scale;
            float drawX = (page.getMediaBox().getWidth() - drawW) / 2F;
            float drawY = (page.getMediaBox().getHeight() - drawH) / 2F;

            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.drawImage(image, drawX, drawY, drawW, drawH);
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (IOException | RuntimeException ex) {
            log.error("Failed to convert contract image to A4 PDF [name={}]", imageName, ex);
            throw new BusinessException(ResultCode.BAD_REQUEST, "图片转 PDF 失败，请确认图片格式合法且未损坏", ex);
        }
    }

    /**
     * Draw a transparent handwritten signature PNG centered inside a normalized template sign box.
     */
    public byte[] stampSignatureInBox(
            byte[] sourcePdfBytes,
            SignFieldDTO field,
            String signatureImageBase64
    ) {
        if (sourcePdfBytes == null || sourcePdfBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF bytes must not be empty");
        }
        if (signatureImageBase64 == null || signatureImageBase64.isBlank()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名图片不能为空");
        }

        byte[] imgBytes = decodeBase64Image(signatureImageBase64);
        if (imgBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名图片解码为空");
        }

        try (PDDocument document = Loader.loadPDF(sourcePdfBytes);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF contains no pages");
            }
            field.validate(pageCount);

            PDPage page = document.getPage(field.getPage() - 1);
            PDRectangle cropBox = page.getCropBox();
            int rotation = normalizeRotation(page.getRotation());
            float displayW = (rotation == 90 || rotation == 270) ? cropBox.getHeight() : cropBox.getWidth();
            float displayH = (rotation == 90 || rotation == 270) ? cropBox.getWidth() : cropBox.getHeight();

            // Convert top-left normalized box ratios into display-space bottom-left coordinates
            BoxPlacement targetBox = computeBoxPlacement(field, displayW, displayH);

            try (PDPageContentStream stream = new PDPageContentStream(
                    document,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
            )) {
                applyVisualRotationTransform(stream, cropBox, rotation);

                // Aspect-fit handwritten signature cleanly inside the designated box without extra borders
                PDImageXObject imageObject = PDImageXObject.createFromByteArray(document, imgBytes, "sig_box");
                float imgW = Math.max(1F, imageObject.getWidth());
                float imgH = Math.max(1F, imageObject.getHeight());
                float scale = Math.min(targetBox.width() / imgW, targetBox.height() / imgH);
                float drawW = imgW * scale;
                float drawH = imgH * scale;
                float drawX = targetBox.x() + (targetBox.width() - drawW) / 2F;
                float drawY = targetBox.y() + (targetBox.height() - drawH) / 2F;
                stream.drawImage(imageObject, drawX, drawY, drawW, drawH);
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("Failed to stamp handwritten signature inside box [page={}]", field.getPage(), ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "合同签名合成失败", ex);
        }
    }

    /**
     * Overlay an enterprise electronic seal centered inside a normalized template seal box.
     */
    public byte[] stampCompanySealInBox(
            byte[] sourcePdfBytes,
            String orgName,
            String sealName,
            String sealType,
            SignFieldDTO field,
            byte[] sealImageBytes
    ) {
        if (sourcePdfBytes == null || sourcePdfBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF bytes must not be empty");
        }

        try (PDDocument document = Loader.loadPDF(sourcePdfBytes);
             FontBundle fonts = loadFontBundle(document);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Source PDF contains no pages");
            }
            field.validate(pageCount);

            PDPage page = document.getPage(field.getPage() - 1);
            PDRectangle cropBox = page.getCropBox();
            int rotation = normalizeRotation(page.getRotation());
            float displayW = (rotation == 90 || rotation == 270) ? cropBox.getHeight() : cropBox.getWidth();
            float displayH = (rotation == 90 || rotation == 270) ? cropBox.getWidth() : cropBox.getHeight();
            BoxPlacement targetBox = computeBoxPlacement(field, displayW, displayH);

            try (PDPageContentStream stream = new PDPageContentStream(
                    document,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
            )) {
                applyVisualRotationTransform(stream, cropBox, rotation);

                // Fit circular seal emblem symmetrically inside the designated rectangle
                float diameter = Math.max(24F, Math.min(targetBox.width(), targetBox.height()));
                float radius = diameter / 2F;
                float centerX = targetBox.x() + targetBox.width() / 2F;
                float centerY = targetBox.y() + targetBox.height() / 2F;

                Color sealRed = new Color(185, 28, 28);
                stream.setStrokingColor(sealRed);
                stream.setLineWidth(Math.max(1.2F, diameter * 0.025F));
                drawCircle(stream, centerX, centerY, radius - 1.5F);
                stream.setLineWidth(Math.max(0.6F, diameter * 0.012F));
                drawCircle(stream, centerX, centerY, radius * 0.85F);

                if (sealImageBytes != null && sealImageBytes.length > 0) {
                    try {
                        PDImageXObject imageObject = PDImageXObject.createFromByteArray(document, sealImageBytes, "seal_box");
                        float imgSize = diameter * 0.72F;
                        stream.drawImage(imageObject, centerX - imgSize / 2F, centerY - imgSize / 2F, imgSize, imgSize);
                    } catch (IOException | RuntimeException ex) {
                        log.warn("Failed to embed custom seal image inside box: {}", ex.getMessage());
                    }
                } else {
                    float fontSize = Math.max(5.5F, Math.min(8.5F, diameter * 0.095F));
                    stream.setNonStrokingColor(new Color(153, 27, 27));
                    stream.beginText();
                    stream.setFont(fonts.boldFont(), fontSize);
                    stream.newLineAtOffset(centerX - radius * 0.62F, centerY + fontSize * 0.4F);
                    stream.showText(toRenderableText(
                            truncate(safeString(orgName), 14),
                            fonts.boldFont(),
                            fonts.unicodeCapable()
                    ));
                    stream.setFont(fonts.regularFont(), Math.max(4.8F, fontSize * 0.82F));
                    stream.newLineAtOffset(0, -(fontSize * 1.35F));
                    stream.showText(toRenderableText(
                            truncate(safeString(sealName), 12),
                            fonts.regularFont(),
                            fonts.unicodeCapable()
                    ));
                    stream.endText();
                }
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("Failed to stamp enterprise seal inside box [page={}]", field.getPage(), ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "企业印章合成失败", ex);
        }
    }

    /**
     * Resolve exact visual-space PDF coordinates for a normalized SignFieldDTO on a given PDF page.
     */
    public BoxPlacement resolveBoxPlacement(byte[] sourcePdfBytes, SignFieldDTO field) {
        try (PDDocument document = Loader.loadPDF(sourcePdfBytes)) {
            int pageCount = document.getNumberOfPages();
            field.validate(pageCount);
            PDPage page = document.getPage(field.getPage() - 1);
            PDRectangle cropBox = page.getCropBox();
            int rotation = normalizeRotation(page.getRotation());
            float displayW = (rotation == 90 || rotation == 270) ? cropBox.getHeight() : cropBox.getWidth();
            float displayH = (rotation == 90 || rotation == 270) ? cropBox.getWidth() : cropBox.getHeight();
            return computeBoxPlacement(field, displayW, displayH);
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "无法解析 PDF 页面尺寸", ex);
        }
    }

    /**
     * Compute bottom-left display rectangle points from top-left normalized ratios.
     */
    private BoxPlacement computeBoxPlacement(SignFieldDTO field, float displayW, float displayH) {
        float boxW = field.getWRatio().floatValue() * displayW;
        float boxH = field.getHRatio().floatValue() * displayH;
        float boxX = field.getXRatio().floatValue() * displayW;
        float boxY = displayH - (field.getYRatio().floatValue() + field.getHRatio().floatValue()) * displayH;
        return new BoxPlacement(field.getPage(), boxX, boxY, boxW, boxH);
    }

    /**
     * Normalize PDF page rotation angle to one of 0, 90, 180, or 270 degrees.
     */
    private int normalizeRotation(int rawRotation) {
        int mod = ((rawRotation % 360) + 360) % 360;
        if (mod == 90 || mod == 180 || mod == 270) {
            return mod;
        }
        return 0;
    }

    /**
     * Transform content stream so coordinates map from upright visual display space into raw PDF page space.
     */
    private void applyVisualRotationTransform(
            PDPageContentStream stream,
            PDRectangle cropBox,
            int rotation
    ) throws IOException {
        float lx = cropBox.getLowerLeftX();
        float ly = cropBox.getLowerLeftY();
        float w = cropBox.getWidth();
        float h = cropBox.getHeight();

        if (rotation == 90) {
            stream.transform(new Matrix(0, 1, -1, 0, lx + w, ly));
            return;
        }
        if (rotation == 180) {
            stream.transform(new Matrix(-1, 0, 0, -1, lx + w, ly + h));
            return;
        }
        if (rotation == 270) {
            stream.transform(new Matrix(0, -1, 1, 0, lx, ly + h));
            return;
        }
        if (lx != 0F || ly != 0F) {
            stream.transform(new Matrix(1, 0, 0, 1, lx, ly));
        }
    }

    /**
     * Render a titled multi-page A4 PDF document from structured plain-text lines.
     */
    private byte[] renderTextDocument(String heading, List<String> lines) {
        try (PDDocument document = new PDDocument();
             FontBundle fonts = loadFontBundle(document);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDPageContentStream stream = new PDPageContentStream(document, page);

            try {
                // Draw heading on first page
                stream.beginText();
                stream.setFont(fonts.boldFont(), 15);
                stream.newLineAtOffset(PAGE_MARGIN_X, PAGE_START_Y);
                stream.showText(toRenderableText(heading, fonts.boldFont(), fonts.unicodeCapable()));
                stream.endText();

                float cursorY = PAGE_START_Y - 30F;
                for (String line : lines) {
                    if (cursorY < PAGE_BOTTOM_Y) {
                        stream.close();
                        page = new PDPage(PDRectangle.A4);
                        document.addPage(page);
                        stream = new PDPageContentStream(document, page);
                        cursorY = PAGE_START_Y;
                    }

                    stream.beginText();
                    stream.setFont(fonts.regularFont(), 10);
                    stream.newLineAtOffset(PAGE_MARGIN_X, cursorY);
                    stream.showText(toRenderableText(line, fonts.regularFont(), fonts.unicodeCapable()));
                    stream.endText();
                    cursorY -= LINE_HEIGHT;
                }
            } finally {
                stream.close();
            }

            document.save(outputStream);
            return outputStream.toByteArray();
        } catch (IOException ex) {
            log.error("Failed to render PDF document [heading={}]", heading, ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Failed to render PDF document", ex);
        }
    }

    /**
     * Approximate a circle path using four cubic Bezier segments and stroke it.
     */
    private void drawCircle(PDPageContentStream stream, float cx, float cy, float r) throws IOException {
        float c = r * CIRCLE_BEZIER_KAPPA;
        stream.moveTo(cx, cy + r);
        stream.curveTo(cx + c, cy + r, cx + r, cy + c, cx + r, cy);
        stream.curveTo(cx + r, cy - c, cx + c, cy - r, cx, cy - r);
        stream.curveTo(cx - c, cy - r, cx - r, cy - c, cx - r, cy);
        stream.curveTo(cx - r, cy + c, cx - c, cy + r, cx, cy + r);
        stream.stroke();
    }

    /**
     * Convert basic HTML content into newline-separated plain text.
     */
    private String htmlToPlainText(String input) {
        if (input == null) {
            return "";
        }
        String withBreaks = HTML_BLOCK_BREAK_PATTERN.matcher(input).replaceAll("\n");
        String stripped = HTML_TAG_PATTERN.matcher(withBreaks).replaceAll("");
        return stripped
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .trim();
    }

    /**
     * Split multi-paragraph text into bounded display lines respecting wide CJK character widths.
     */
    private List<String> wrapParagraphs(String text) {
        List<String> lines = new ArrayList<>();
        String[] paragraphs = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String paragraph : paragraphs) {
            String trimmed = paragraph.trim();
            if (trimmed.isEmpty()) {
                lines.add("");
                continue;
            }

            StringBuilder current = new StringBuilder();
            int units = 0;
            for (int i = 0; i < trimmed.length(); i++) {
                char ch = trimmed.charAt(i);
                int charWidth = ch > 127 ? 2 : 1;
                if (units + charWidth > MAX_LINE_UNITS) {
                    lines.add(current.toString());
                    current.setLength(0);
                    units = 0;
                }
                current.append(ch);
                units += charWidth;
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
            }
        }
        return lines;
    }

    /**
     * Resolve configured CJK font path or auto-detect a system-installed CJK font file.
     */
    private Path resolveCjkFontPath(String configuredPath) {
        if (StringUtils.hasText(configuredPath)) {
            String trimmed = configuredPath.trim();
            if (CommonConstants.PDF_FONT_DISABLED_NONE.equalsIgnoreCase(trimmed)
                    || CommonConstants.PDF_FONT_DISABLED_VALUE.equalsIgnoreCase(trimmed)) {
                return null;
            }
            Path customPath = Paths.get(trimmed).toAbsolutePath().normalize();
            if (Files.isRegularFile(customPath)) {
                log.info("PDF CJK font enabled from configured path: {}", customPath);
                return customPath;
            }
            log.warn("Configured PDF CJK font not found at {}; falling back to Standard14 ASCII-safe mode", customPath);
            return null;
        }

        // Auto-probe common OS-installed CJK fonts without bundling large font binaries in repository
        for (String candidate : SYSTEM_CJK_FONT_CANDIDATES) {
            Path candidatePath = Paths.get(candidate);
            if (Files.isRegularFile(candidatePath)) {
                log.info("PDF CJK font auto-detected at: {}", candidatePath);
                return candidatePath;
            }
        }

        log.info("No system CJK font found; PDF rendering will use Standard14 fonts with ASCII-safe fallback");
        return null;
    }

    /**
     * Load either a subset-embedded CJK TrueType font or Standard14 Helvetica fallback fonts for a document.
     */
    private FontBundle loadFontBundle(PDDocument document) {
        if (resolvedCjkFontPath != null) {
            try {
                String lowerName = resolvedCjkFontPath.getFileName().toString().toLowerCase(Locale.ROOT);
                if (lowerName.endsWith(".ttc")) {
                    TrueTypeCollection collection = new TrueTypeCollection(resolvedCjkFontPath.toFile());
                    AtomicReference<TrueTypeFont> firstFont = new AtomicReference<>();
                    collection.processAllFonts(ttf -> {
                        if (firstFont.get() == null) {
                            firstFont.set(ttf);
                        }
                    });
                    if (firstFont.get() != null) {
                        PDFont cjkFont = PDType0Font.load(document, firstFont.get(), true);
                        return new FontBundle(cjkFont, cjkFont, true, collection);
                    }
                    collection.close();
                } else {
                    PDFont cjkFont = PDType0Font.load(document, resolvedCjkFontPath.toFile());
                    return new FontBundle(cjkFont, cjkFont, true, null);
                }
            } catch (IOException | RuntimeException ex) {
                log.warn("Failed to load CJK font {}, falling back to Standard14 ASCII mode: {}",
                        resolvedCjkFontPath, ex.getMessage());
            }
        }

        PDType1Font boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font regularFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        return new FontBundle(boldFont, regularFont, false, null);
    }

    /**
     * Decode an optional data URI or raw Base64 image string into bytes.
     */
    private byte[] decodeBase64Image(String rawBase64) {
        String normalized = rawBase64.trim();
        int commaIndex = normalized.indexOf(',');
        if (commaIndex >= 0) {
            normalized = normalized.substring(commaIndex + 1);
        }
        try {
            return Base64.getDecoder().decode(normalized);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid base64 signature image payload", ex);
        }
    }

    /**
     * Prepare text for PDFBox showText while preserving CJK glyphs when a Unicode font is loaded.
     */
    private String toRenderableText(String input, PDFont font, boolean unicodeCapable) {
        if (input == null) {
            return "";
        }
        if (!unicodeCapable) {
            return toAsciiSafe(input);
        }

        // Normalize control characters and verify every Unicode code point can be encoded by the loaded font
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); ) {
            int codePoint = input.codePointAt(i);
            int charCount = Character.charCount(codePoint);
            i += charCount;

            if (codePoint == '\r' || codePoint == '\n' || codePoint == '\t') {
                builder.append(' ');
                continue;
            }
            if (codePoint < 32) {
                continue;
            }

            String glyph = new String(Character.toChars(codePoint));
            try {
                font.encode(glyph);
                builder.append(glyph);
            } catch (IOException | IllegalArgumentException ex) {
                builder.append('?');
            }
        }
        return builder.toString();
    }

    /**
     * Replace non-ASCII characters so Standard14 PDF fonts never throw encoding exceptions.
     */
    private String toAsciiSafe(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch >= 32 && ch <= 126) {
                builder.append(ch);
            } else {
                builder.append(String.format("\\u%04x", (int) ch));
            }
        }
        return builder.toString();
    }

    /**
     * Return empty string for null text inputs.
     */
    private String safeString(String input) {
        return input == null ? "" : input;
    }

    /**
     * Truncate text to the specified maximum length.
     */
    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }

    /**
     * Closeable holder for active PDF fonts and any underlying TrueTypeCollection handle.
     */
    private record FontBundle(
            PDFont boldFont,
            PDFont regularFont,
            boolean unicodeCapable,
            TrueTypeCollection collection
    ) implements AutoCloseable {

        /**
         * Release underlying TrueTypeCollection file handle after PDF serialization completes.
         */
        @Override
        public void close() throws IOException {
            if (collection != null) {
                collection.close();
            }
        }
    }
}
