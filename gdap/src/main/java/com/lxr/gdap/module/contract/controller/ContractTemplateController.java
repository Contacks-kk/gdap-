package com.lxr.gdap.module.contract.controller;

import com.lxr.gdap.common.annotation.AuditOperation;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import com.lxr.gdap.module.contract.dto.TemplateCreateRequest;
import com.lxr.gdap.module.contract.dto.TemplateDetailResponse;
import com.lxr.gdap.module.contract.dto.TemplateVersionCreateRequest;
import com.lxr.gdap.module.contract.entity.ContractTemplate;
import com.lxr.gdap.module.contract.entity.ContractTemplateVersion;
import com.lxr.gdap.module.contract.service.ContractTemplateService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.RequireOrgPerm;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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
 * REST controller for organization-scoped contract templates, versioning, publishing, and snapshot download.
 */
@Tag(name = "Contract Templates", description = "Versioned labor contract template endpoints")
@RestController
@RequestMapping("/api/templates")
public class ContractTemplateController {

    private final ContractTemplateService templateService;

    /**
     * Construct contract template controller.
     */
    public ContractTemplateController(ContractTemplateService templateService) {
        this.templateService = templateService;
    }

    /**
     * List templates strictly belonging to the active organization (active members only).
     */
    @Operation(summary = "List contract templates")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_VIEW)
    @GetMapping
    public Result<List<ContractTemplate>> listTemplates() {
        return Result.ok(templateService.listTemplates());
    }

    /**
     * Get template header and visible versions scoped to active organization.
     */
    @Operation(summary = "Get contract template detail")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_VIEW)
    @GetMapping("/{id}")
    public Result<TemplateDetailResponse> getTemplate(@PathVariable Long id) {
        return Result.ok(templateService.getTemplateDetail(id));
    }

    /**
     * List versions of a template; filters out DRAFT rows unless caller has template:draft.
     */
    @Operation(summary = "List template versions")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_VIEW)
    @GetMapping("/{id}/versions")
    public Result<List<ContractTemplateVersion>> listVersions(@PathVariable Long id) {
        return Result.ok(templateService.listVersions(id));
    }

    /**
     * Create a new template header along with initial DRAFT version 1.
     */
    @Operation(summary = "Create contract template with draft v1")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_DRAFT)
    @AuditOperation(module = "TEMPLATE", action = "CREATE_TEMPLATE")
    @PostMapping
    public Result<TemplateDetailResponse> createTemplate(@Valid @RequestBody TemplateCreateRequest request) {
        return Result.ok(templateService.createTemplate(request));
    }

    /**
     * Create a new template header along with initial DRAFT version 1 from an uploaded file.
     */
    @Operation(summary = "Upload contract template file (PDF/Image/Word)")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_DRAFT)
    @AuditOperation(module = "TEMPLATE", action = "UPLOAD_TEMPLATE")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<TemplateDetailResponse> uploadTemplate(
            @RequestParam("templateCode") String templateCode,
            @RequestParam("templateName") String templateName,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "changeSummary", required = false) String changeSummary,
            @RequestParam("file") MultipartFile file
    ) {
        return Result.ok(templateService.createTemplateFromFile(
                templateCode,
                templateName,
                category,
                changeSummary,
                file
        ));
    }

    /**
     * Append a new DRAFT version (versionNo + 1) to an existing organization template.
     */
    @Operation(summary = "Create draft template version")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_DRAFT)
    @AuditOperation(module = "TEMPLATE", action = "CREATE_TEMPLATE_VERSION")
    @PostMapping("/{id}/versions")
    public Result<ContractTemplateVersion> createVersion(
            @PathVariable Long id,
            @Valid @RequestBody TemplateVersionCreateRequest request
    ) {
        return Result.ok(templateService.createDraftVersion(id, request));
    }

    /**
     * Append a new FILE-backed DRAFT version (versionNo + 1) by uploading PDF/Image/Word.
     */
    @Operation(summary = "Upload new draft template version file")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_DRAFT)
    @AuditOperation(module = "TEMPLATE", action = "UPLOAD_TEMPLATE_VERSION")
    @PostMapping(value = "/{id}/versions/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<ContractTemplateVersion> uploadVersion(
            @PathVariable Long id,
            @RequestParam(value = "changeSummary", required = false) String changeSummary,
            @RequestParam("file") MultipartFile file
    ) {
        return Result.ok(templateService.createDraftVersionFromFile(id, changeSummary, file));
    }

    /**
     * Save or update normalized signature/seal box coordinates on a DRAFT template version.
     */
    @Operation(summary = "Save draft template signature box coordinates")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_DRAFT)
    @AuditOperation(module = "TEMPLATE", action = "SAVE_TEMPLATE_SIGN_FIELDS")
    @PutMapping("/{id}/versions/{versionId}/sign-fields")
    public Result<ContractTemplateVersion> saveSignFields(
            @PathVariable Long id,
            @PathVariable Long versionId,
            @RequestBody List<SignFieldDTO> signFields
    ) {
        return Result.ok(templateService.saveSignFields(id, versionId, signFields));
    }

    /**
     * Publish a DRAFT template version as an immutable PDF and anchor its hash on chain.
     */
    @Operation(summary = "Publish and anchor template version")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_PUBLISH)
    @AuditOperation(module = "TEMPLATE", action = "PUBLISH_TEMPLATE_VERSION")
    @PostMapping("/{id}/versions/{versionId}/publish")
    public Result<ContractTemplateVersion> publishVersion(
            @PathVariable Long id,
            @PathVariable Long versionId
    ) {
        LoginUser operator = SecurityUtils.requireCurrentUser();
        return Result.ok(templateService.publishVersion(id, versionId, operator.getUserId()));
    }

    /**
     * Download persisted immutable PDF bytes of a template version.
     */
    @Operation(summary = "Download template version PDF")
    @RequireOrgPerm(PermissionConstants.TEMPLATE_VIEW)
    @GetMapping("/{id}/versions/{versionId}/download")
    public ResponseEntity<byte[]> downloadVersion(
            @PathVariable Long id,
            @PathVariable Long versionId
    ) {
        byte[] pdfBytes = templateService.downloadVersionPdf(id, versionId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename("template_" + id + "_v" + versionId + ".pdf").build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }
}
