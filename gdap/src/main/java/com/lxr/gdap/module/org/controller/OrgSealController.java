package com.lxr.gdap.module.org.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.org.dto.OrgSealDTO;
import com.lxr.gdap.module.org.dto.SealCreateRequest;
import com.lxr.gdap.module.org.dto.SealStatusUpdateRequest;
import com.lxr.gdap.module.org.service.OrgSealService;
import com.lxr.gdap.security.RequireOrgPerm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * REST controller for organization electronic seal management.
 */
@Tag(name = "Org Seals", description = "Organization electronic seal upload and lifecycle endpoints")
@RestController
@RequestMapping("/api/org/seals")
public class OrgSealController {

    private final OrgSealService orgSealService;

    /**
     * Construct organization seal controller.
     */
    public OrgSealController(OrgSealService orgSealService) {
        this.orgSealService = orgSealService;
    }

    /**
     * List electronic seals belonging to the active organization.
     */
    @Operation(summary = "List organization seals")
    @RequireOrgPerm
    @GetMapping
    public Result<List<OrgSealDTO>> listSeals() {
        return Result.ok(orgSealService.listSeals());
    }

    /**
     * Create an organization seal via multipart file upload.
     */
    @Operation(summary = "Upload organization seal image (multipart)")
    @AuditOperation(module = "ORG", action = "CREATE_SEAL")
    @RequireOrgPerm(PermissionConstants.ORG_SEAL_MANAGE)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<OrgSealDTO> createSealMultipart(
            @RequestParam("sealName") String sealName,
            @RequestParam(value = "sealType", defaultValue = "OFFICIAL") String sealType,
            @RequestParam(value = "sourceType", required = false) String sourceType,
            @RequestParam(value = "custodianMemberId", required = false) Long custodianMemberId,
            @RequestParam("file") MultipartFile file
    ) {
        return Result.ok(
                orgSealService.createSealFromMultipart(sealName, sealType, sourceType, custodianMemberId, file)
        );
    }

    /**
     * Create an organization seal via JSON base64 image payload.
     */
    @Operation(summary = "Create organization seal image (base64)")
    @AuditOperation(module = "ORG", action = "CREATE_SEAL")
    @RequireOrgPerm(PermissionConstants.ORG_SEAL_MANAGE)
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public Result<OrgSealDTO> createSealBase64(@Valid @RequestBody SealCreateRequest request) {
        return Result.ok(orgSealService.createSealFromBase64(request));
    }

    /**
     * Stream an electronic seal image belonging to the active organization.
     */
    @Operation(summary = "Preview organization seal image")
    @RequireOrgPerm
    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> getSealImage(@PathVariable Long id) {
        OrgSealService.SealImagePayload payload = orgSealService.getSealImage(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .cacheControl(CacheControl.noStore())
                .body(payload.bytes());
    }

    /**
     * Enable or disable an organization seal.
     */
    @Operation(summary = "Update seal enabled status")
    @AuditOperation(module = "ORG", action = "UPDATE_SEAL_STATUS")
    @RequireOrgPerm(PermissionConstants.ORG_SEAL_MANAGE)
    @PutMapping("/{id}/status")
    public Result<OrgSealDTO> updateSealStatus(
            @PathVariable Long id,
            @Valid @RequestBody SealStatusUpdateRequest request
    ) {
        return Result.ok(orgSealService.updateSealStatus(id, request.getStatus()));
    }
}
