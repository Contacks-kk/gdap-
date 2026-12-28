package com.lxr.gdap.module.personal.controller;

import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.util.RequestMetaUtils;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.contract.dto.ContractTimelineResponse;
import com.lxr.gdap.module.org.dto.OrgSealDTO;
import com.lxr.gdap.module.org.dto.SealCreateRequest;
import com.lxr.gdap.module.org.dto.SealStatusUpdateRequest;
import com.lxr.gdap.module.org.service.OrgSealService;
import com.lxr.gdap.module.personal.dto.PersonalAmendmentDecisionRequest;
import com.lxr.gdap.module.personal.dto.PersonalAmendmentRequest;
import com.lxr.gdap.module.personal.dto.PersonalClaimResponse;
import com.lxr.gdap.module.personal.dto.PersonalContractDetailResponse;
import com.lxr.gdap.module.personal.dto.PersonalContractSummaryDTO;
import com.lxr.gdap.module.personal.dto.PersonalInviteDTO;
import com.lxr.gdap.module.personal.dto.PersonalInvitePreviewResponse;
import com.lxr.gdap.module.personal.dto.PersonalInviteRegenerateRequest;
import com.lxr.gdap.module.personal.dto.PersonalSignRequest;
import com.lxr.gdap.module.personal.dto.PersonalTemplateDTO;
import com.lxr.gdap.module.personal.dto.PersonalTemplateUpdateRequest;
import com.lxr.gdap.module.personal.service.PersonalContractService;
import com.lxr.gdap.module.personal.service.PersonalSealService;
import com.lxr.gdap.module.personal.service.PersonalTemplateService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * REST controller for org-free personal C2C contracts, invitations, signing, and amendments.
 */
@Tag(name = "Personal Contracts", description = "Personal C2C contract signing, invite claiming, and evidence endpoints")
@RestController
@RequestMapping("/api/personal")
public class PersonalContractController {

    private final PersonalContractService personalContractService;
    private final PersonalTemplateService personalTemplateService;
    private final PersonalSealService personalSealService;

    /**
     * Construct personal contract controller.
     */
    public PersonalContractController(
            PersonalContractService personalContractService,
            PersonalTemplateService personalTemplateService,
            PersonalSealService personalSealService
    ) {
        this.personalContractService = personalContractService;
        this.personalTemplateService = personalTemplateService;
        this.personalSealService     = personalSealService;
    }

    /**
     * List personal C2C contracts visible to the authenticated user.
     */
    @Operation(summary = "List personal contracts")
    @GetMapping("/contracts")
    public Result<PageResult<PersonalContractSummaryDTO>> listContracts(
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String contractType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.listContracts(
                user.getUserId(),
                filter,
                contractType,
                keyword,
                pageNum,
                pageSize
        ));
    }

    /**
     * Create a personal C2C contract from an uploaded file or template, stamp Party A signature, and generate an invite link.
     */
    @Operation(summary = "Create personal contract and invite counterparty")
    @PostMapping(value = "/contracts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<PersonalContractDetailResponse> createContract(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "templateId", required = false) Long templateId,
            @RequestParam(value = "saveAsTemplate", required = false) Boolean saveAsTemplate,
            @RequestParam(value = "templateName", required = false) String templateName,
            @RequestParam("title") String title,
            @RequestParam(value = "contractType", required = false) String contractType,
            @RequestParam(value = "signFieldsJson", required = false) String signFieldsJson,
            @RequestParam("signatureImageBase64") String signatureImageBase64,
            @RequestParam(value = "effectiveDate", required = false) String effectiveDate,
            @RequestParam(value = "expireDate", required = false) String expireDate,
            @RequestParam(value = "bindPhone", required = false) String bindPhone,
            @RequestParam(value = "expectedNameHint", required = false) String expectedNameHint,
            @RequestParam(value = "expireHours", required = false) Integer expireHours,
            @RequestParam(value = "remark", required = false) String remark,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.createContract(
                file,
                templateId,
                saveAsTemplate,
                templateName,
                title,
                contractType,
                signFieldsJson,
                signatureImageBase64,
                effectiveDate,
                expireDate,
                bindPhone,
                expectedNameHint,
                expireHours,
                remark,
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        ));
    }

    /**
     * Retrieve full detail aggregate for a personal contract accessible to the caller.
     */
    @Operation(summary = "Get personal contract detail")
    @GetMapping("/contracts/{id}")
    public Result<PersonalContractDetailResponse> getContractDetail(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.getContractDetail(id, user.getUserId()));
    }

    /**
     * Retrieve version lineage, amendments, and blockchain evidence history for a personal contract.
     */
    @Operation(summary = "Get personal contract timeline")
    @GetMapping("/contracts/{id}/timeline")
    public Result<ContractTimelineResponse> getContractTimeline(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.getContractTimeline(id, user.getUserId()));
    }

    /**
     * Retrieve confirmed blockchain evidence records for a personal contract.
     */
    @Operation(summary = "Get personal contract evidence history")
    @GetMapping("/contracts/{id}/evidence-history")
    public Result<List<BlockchainRecord>> getEvidenceHistory(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.getEvidenceHistory(id, user.getUserId()));
    }

    /**
     * Download persisted PDF bytes for a specific version of a personal contract.
     */
    @Operation(summary = "Download personal contract version PDF")
    @GetMapping("/contracts/{id}/versions/{versionNo}/download")
    public ResponseEntity<byte[]> downloadVersion(
            @PathVariable Long id,
            @PathVariable Integer versionNo
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        byte[] pdfBytes = personalContractService.downloadVersionPdf(id, versionNo, user.getUserId());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename("personal_contract_" + id + "_v" + versionNo + ".pdf").build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }

    /**
     * Execute Party B handwritten signing and atomically anchor the finalized contract on chain.
     */
    @Operation(summary = "Sign personal contract as Party B")
    @PostMapping("/contracts/{id}/sign")
    public Result<PersonalContractDetailResponse> signContract(
            @PathVariable Long id,
            @Valid @RequestBody PersonalSignRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.signContract(
                id,
                request,
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        ));
    }

    /**
     * Cancel an unfinalized personal contract and revoke its active invite links (initiator only).
     */
    @Operation(summary = "Cancel personal contract")
    @PostMapping("/contracts/{id}/cancel")
    public Result<Void> cancelContract(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        personalContractService.cancelContract(id, user.getUserId());
        return Result.ok();
    }

    /**
     * Revoke existing active invitations and issue a fresh signing link while Party B is unclaimed.
     */
    @Operation(summary = "Regenerate personal contract invite link")
    @PostMapping("/contracts/{id}/invites/regenerate")
    public Result<PersonalInviteDTO> regenerateInvite(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) PersonalInviteRegenerateRequest request
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.regenerateInvite(id, request, user.getUserId()));
    }

    /**
     * Propose a personal amendment or termination without requiring an enterprise seal step.
     */
    @Operation(summary = "Propose personal contract amendment or termination")
    @PostMapping("/contracts/{id}/amendments")
    public Result<PersonalContractDetailResponse> proposeAmendment(
            @PathVariable Long id,
            @Valid @RequestBody PersonalAmendmentRequest request
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.proposeAmendment(id, request, user.getUserId()));
    }

    /**
     * Accept or reject a pending personal amendment or termination proposal.
     */
    @Operation(summary = "Decide personal contract amendment or termination")
    @PostMapping("/amendments/{amendmentId}/decision")
    public Result<PersonalContractDetailResponse> decideAmendment(
            @PathVariable Long amendmentId,
            @Valid @RequestBody PersonalAmendmentDecisionRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.decideAmendment(
                amendmentId,
                request,
                user,
                RequestMetaUtils.resolveClientIp(httpRequest),
                RequestMetaUtils.resolveUserAgent(httpRequest)
        ));
    }

    /**
     * Return a sanitized public preview for a personal signing invitation link.
     */
    @Operation(summary = "Preview personal contract invite (public)")
    @GetMapping("/invites/preview/{token}")
    public Result<PersonalInvitePreviewResponse> previewInvite(@PathVariable String token) {
        return Result.ok(personalContractService.previewInvite(token));
    }

    /**
     * Claim a single-use personal signing invitation and bind the authenticated caller as Party B.
     */
    @Operation(summary = "Claim personal contract invite")
    @PostMapping("/invites/{token}/claim")
    public Result<PersonalClaimResponse> claimInvite(@PathVariable String token) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalContractService.claimInvite(token, user.getUserId()));
    }

    /**
     * List reusable personal contract templates owned by the authenticated user.
     */
    @Operation(summary = "List personal contract templates")
    @GetMapping("/templates")
    public Result<List<PersonalTemplateDTO>> listTemplates(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalTemplateService.listTemplates(user.getUserId(), category, keyword));
    }

    /**
     * Retrieve a single personal contract template owned by the authenticated user.
     */
    @Operation(summary = "Get personal contract template detail")
    @GetMapping("/templates/{id}")
    public Result<PersonalTemplateDTO> getTemplate(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalTemplateService.getTemplate(id, user.getUserId()));
    }

    /**
     * Stream raw PDF bytes for a personal contract template owned by the authenticated user.
     */
    @Operation(summary = "Download personal contract template PDF")
    @GetMapping("/templates/{id}/file")
    public ResponseEntity<byte[]> getTemplateFile(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        byte[] pdfBytes = personalTemplateService.downloadTemplatePdf(id, user.getUserId());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.inline().filename("personal_template_" + id + ".pdf").build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }

    /**
     * Create a reusable personal contract template from an uploaded file and signature box configuration.
     */
    @Operation(summary = "Create personal contract template")
    @PostMapping(value = "/templates", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<PersonalTemplateDTO> createTemplate(
            @RequestParam("file") MultipartFile file,
            @RequestParam("templateName") String templateName,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam("signFieldsJson") String signFieldsJson,
            @RequestParam(value = "changeSummary", required = false) String changeSummary
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalTemplateService.createTemplate(
                file,
                templateName,
                category,
                signFieldsJson,
                changeSummary,
                user.getUserId()
        ));
    }

    /**
     * Update metadata or default signature boxes on a personal contract template owned by the caller.
     */
    @Operation(summary = "Update personal contract template")
    @PutMapping("/templates/{id}")
    public Result<PersonalTemplateDTO> updateTemplate(
            @PathVariable Long id,
            @Valid @RequestBody PersonalTemplateUpdateRequest request
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalTemplateService.updateTemplate(id, request, user.getUserId()));
    }

    /**
     * Logically delete a personal contract template owned by the caller.
     */
    @Operation(summary = "Delete personal contract template")
    @DeleteMapping("/templates/{id}")
    public Result<Void> deleteTemplate(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        personalTemplateService.deleteTemplate(id, user.getUserId());
        return Result.ok();
    }

    /**
     * List personal electronic seals and handwritten signatures owned by the caller.
     */
    @Operation(summary = "List personal seals and handwritten signatures")
    @GetMapping("/seals")
    public Result<List<OrgSealDTO>> listSeals() {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalSealService.listSeals(user.getUserId()));
    }

    /**
     * Create a personal seal or handwritten signature via JSON base64 image payload.
     */
    @Operation(summary = "Create personal seal or signature (base64)")
    @PostMapping(value = "/seals", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Result<OrgSealDTO> createSealBase64(@Valid @RequestBody SealCreateRequest request) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalSealService.createSealFromBase64(user.getUserId(), request));
    }

    /**
     * Create a personal seal or handwritten signature via multipart file upload.
     */
    @Operation(summary = "Upload personal seal or signature image (multipart)")
    @PostMapping(value = "/seals", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<OrgSealDTO> createSealMultipart(
            @RequestParam("sealName") String sealName,
            @RequestParam(value = "sealType", required = false) String sealType,
            @RequestParam(value = "sourceType", required = false) String sourceType,
            @RequestParam("file") MultipartFile file
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalSealService.createSealFromMultipart(
                user.getUserId(),
                sealName,
                sealType,
                sourceType,
                file
        ));
    }

    /**
     * Stream an authenticated image for a personal seal or signature owned by the caller.
     */
    @Operation(summary = "Preview personal seal or signature image")
    @GetMapping("/seals/{id}/image")
    public ResponseEntity<byte[]> getSealImage(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        OrgSealService.SealImagePayload payload = personalSealService.getSealImage(user.getUserId(), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .cacheControl(CacheControl.noStore())
                .body(payload.bytes());
    }

    /**
     * Enable or disable a personal seal or handwritten signature owned by the caller.
     */
    @Operation(summary = "Update personal seal enabled status")
    @PutMapping("/seals/{id}/status")
    public Result<OrgSealDTO> updateSealStatus(
            @PathVariable Long id,
            @Valid @RequestBody SealStatusUpdateRequest request
    ) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        return Result.ok(personalSealService.updateSealStatus(user.getUserId(), id, request.getStatus()));
    }

    /**
     * Logically delete a personal seal or handwritten signature owned by the caller.
     */
    @Operation(summary = "Delete personal seal or handwritten signature")
    @DeleteMapping("/seals/{id}")
    public Result<Void> deleteSeal(@PathVariable Long id) {
        LoginUser user = SecurityUtils.requireCurrentUser();
        personalSealService.deleteSeal(user.getUserId(), id);
        return Result.ok();
    }
}
