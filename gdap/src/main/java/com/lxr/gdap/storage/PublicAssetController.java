package com.lxr.gdap.storage;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Public read-only asset proxy for non-sensitive organization logos and user avatars stored in gdap-public.
 */
@Tag(name = "Public Assets", description = "Public non-sensitive logo and avatar delivery endpoints")
@RestController
@RequestMapping("/api/assets/public")
public class PublicAssetController {

    private static final Set<String> ALLOWED_CATEGORIES = Set.of("logos", "avatars");
    private static final Pattern OWNER_ID_PATTERN = Pattern.compile("^[0-9]{1,20}$");
    private static final Pattern FILE_NAME_PATTERN = Pattern.compile("^[a-f0-9]{32}\\.(png|jpg|webp)$");

    private final FileStorageGateway storageGateway;

    /**
     * Construct public asset streaming controller.
     */
    public PublicAssetController(FileStorageGateway storageGateway) {
        this.storageGateway = storageGateway;
    }

    /**
     * Stream a validated non-sensitive logo or avatar image from the public storage bucket.
     */
    @Operation(summary = "Fetch public logo or avatar image")
    @GetMapping("/{category}/{ownerId}/{filename}")
    public ResponseEntity<byte[]> getPublicAsset(
            @PathVariable String category,
            @PathVariable String ownerId,
            @PathVariable String filename
    ) {
        if (!ALLOWED_CATEGORIES.contains(category)
                || !OWNER_ID_PATTERN.matcher(ownerId).matches()
                || !FILE_NAME_PATTERN.matcher(filename).matches()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid public asset path");
        }

        String objectKey = category + "/" + ownerId + "/" + filename;
        byte[] bytes = storageGateway.readPublicObject(objectKey);
        String contentType = ImageAssetValidator.contentTypeByFileName(filename);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
                .body(bytes);
    }
}
