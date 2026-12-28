package com.lxr.gdap.module.contract.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import com.lxr.gdap.module.contract.dto.TemplateCreateRequest;
import com.lxr.gdap.module.contract.dto.TemplateDetailResponse;
import com.lxr.gdap.module.contract.dto.TemplateVersionCreateRequest;
import com.lxr.gdap.module.contract.entity.ContractTemplate;
import com.lxr.gdap.module.contract.entity.ContractTemplateVersion;
import com.lxr.gdap.module.contract.mapper.ContractTemplateMapper;
import com.lxr.gdap.module.contract.mapper.ContractTemplateVersionMapper;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.sign.service.PdfStampService;
import com.lxr.gdap.security.OrgContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Service managing organization-scoped contract templates, immutable versioning, and on-chain publishing.
 */
@Service
public class ContractTemplateService {

    private final ContractTemplateMapper templateMapper;
    private final ContractTemplateVersionMapper templateVersionMapper;
    private final OrgMemberMapper orgMemberMapper;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final DocumentConvertService documentConvertService;
    private final BlockchainEvidenceService blockchainEvidenceService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    /**
     * Construct contract template service with required mappers and collaborators.
     */
    public ContractTemplateService(
            ContractTemplateMapper templateMapper,
            ContractTemplateVersionMapper templateVersionMapper,
            OrgMemberMapper orgMemberMapper,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            DocumentConvertService documentConvertService,
            BlockchainEvidenceService blockchainEvidenceService,
            NotificationService notificationService,
            ObjectMapper objectMapper
    ) {
        this.templateMapper            = templateMapper;
        this.templateVersionMapper     = templateVersionMapper;
        this.orgMemberMapper           = orgMemberMapper;
        this.pdfStampService           = pdfStampService;
        this.storageService            = storageService;
        this.documentConvertService    = documentConvertService;
        this.blockchainEvidenceService = blockchainEvidenceService;
        this.notificationService       = notificationService;
        this.objectMapper              = objectMapper;
    }

    /**
     * Create a new template header and its initial DRAFT version 1 within the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public TemplateDetailResponse createTemplate(TemplateCreateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        String code = request.getTemplateCode().trim();

        Long exists = templateMapper.selectCount(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
                        .eq(ContractTemplate::getTemplateCode, code)
        );
        if (exists != null && exists > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Template code already exists in organization: " + code);
        }

        // Persist template header scoped strictly to orgId
        LocalDateTime now = LocalDateTime.now();
        ContractTemplate template = new ContractTemplate();
        template.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        template.setOrgId(orgId);
        template.setOwnerUserId(null);
        template.setTemplateCode(code);
        template.setTemplateName(request.getTemplateName().trim());
        template.setCategory(
                request.getCategory() == null || request.getCategory().isBlank()
                        ? ContractWorkflowConstants.DEFAULT_TEMPLATE_CATEGORY
                        : request.getCategory().trim()
        );
        template.setLatestVersionNo(CommonConstants.INITIAL_VERSION_NO);
        template.setStatus(CommonConstants.STATUS_ENABLED);
        template.setCreatedByMemberId(memberId);
        template.setCreatedAt(now);
        template.setUpdatedAt(now);
        template.setDeleted(CommonConstants.DELETED_NO);
        templateMapper.insert(template);

        // Append initial DRAFT version 1
        ContractTemplateVersion initialVersion = new ContractTemplateVersion();
        initialVersion.setTemplateId(template.getId());
        initialVersion.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        initialVersion.setOrgId(orgId);
        initialVersion.setOwnerUserId(null);
        initialVersion.setVersionNo(CommonConstants.INITIAL_VERSION_NO);
        initialVersion.setContentHtml(request.getContentHtml());
        initialVersion.setVariablesSchema(request.getVariablesSchema());
        initialVersion.setChangeSummary(
                request.getChangeSummary() != null && !request.getChangeSummary().isBlank()
                        ? request.getChangeSummary().trim()
                        : "Initial draft version"
        );
        initialVersion.setSourceType(ContractWorkflowConstants.TEMPLATE_SOURCE_HTML);
        initialVersion.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT);
        initialVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        initialVersion.setCreatedAt(now);
        templateVersionMapper.insert(initialVersion);

        return TemplateDetailResponse.builder()
                .template(template)
                .latestVersion(initialVersion)
                .versions(List.of(initialVersion))
                .build();
    }

    /**
     * Create a new FILE-backed template header and DRAFT v1 from an uploaded PDF, image, or Word document.
     */
    @Transactional(rollbackFor = Exception.class)
    public TemplateDetailResponse createTemplateFromFile(
            String templateCode,
            String templateName,
            String category,
            String changeSummary,
            MultipartFile file
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        if (!StringUtils.hasText(templateCode) || !StringUtils.hasText(templateName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板编码和模板名称不能为空");
        }

        String code = templateCode.trim();
        Long exists = templateMapper.selectCount(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
                        .eq(ContractTemplate::getTemplateCode, code)
        );
        if (exists != null && exists > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Template code already exists in organization: " + code);
        }

        // Validate and normalize uploaded file into PDF bytes before touching DB
        DocumentConvertService.NormalizedTemplateFile normalized = documentConvertService.normalizeToPdf(file);

        String pdfRef = null;
        String sourceRef = null;
        try {
            pdfRef = storageService.writeTemplatePdfRef(
                    orgId,
                    code,
                    CommonConstants.INITIAL_VERSION_NO,
                    normalized.pdfBytes()
            );
            if (!"pdf".equalsIgnoreCase(normalized.extension())) {
                sourceRef = storageService.writeTemplateSourceRef(
                        orgId,
                        code,
                        CommonConstants.INITIAL_VERSION_NO,
                        normalized.extension(),
                        normalized.sourceBytes()
                );
            }
            String fileHash = Sha256Utils.sha256Hex(normalized.pdfBytes());

            // Persist template header and initial immutable draft version row
            LocalDateTime now = LocalDateTime.now();
            ContractTemplate template = new ContractTemplate();
            template.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
            template.setOrgId(orgId);
            template.setOwnerUserId(null);
            template.setTemplateCode(code);
            template.setTemplateName(templateName.trim());
            template.setCategory(
                    !StringUtils.hasText(category)
                            ? ContractWorkflowConstants.DEFAULT_TEMPLATE_CATEGORY
                            : category.trim()
            );
            template.setLatestVersionNo(CommonConstants.INITIAL_VERSION_NO);
            template.setStatus(CommonConstants.STATUS_ENABLED);
            template.setCreatedByMemberId(memberId);
            template.setCreatedAt(now);
            template.setUpdatedAt(now);
            template.setDeleted(CommonConstants.DELETED_NO);
            templateMapper.insert(template);

            ContractTemplateVersion initialVersion = new ContractTemplateVersion();
            initialVersion.setTemplateId(template.getId());
            initialVersion.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
            initialVersion.setOrgId(orgId);
            initialVersion.setOwnerUserId(null);
            initialVersion.setVersionNo(CommonConstants.INITIAL_VERSION_NO);
            initialVersion.setContentHtml("");
            initialVersion.setSourceType(ContractWorkflowConstants.TEMPLATE_SOURCE_FILE);
            initialVersion.setSourceFileName(normalized.originalFileName());
            initialVersion.setSourceFilePath(sourceRef != null ? sourceRef : pdfRef);
            initialVersion.setSignFieldsJson("[]");
            initialVersion.setTemplateFileName(storageService.extractFileName(pdfRef));
            initialVersion.setTemplateFilePath(pdfRef);
            initialVersion.setTemplateFileHash(fileHash);
            initialVersion.setChangeSummary(
                    StringUtils.hasText(changeSummary) ? changeSummary.trim() : "上传合同文件初始版本"
            );
            initialVersion.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT);
            initialVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            initialVersion.setCreatedAt(now);
            templateVersionMapper.insert(initialVersion);

            return TemplateDetailResponse.builder()
                    .template(template)
                    .latestVersion(initialVersion)
                    .versions(List.of(initialVersion))
                    .build();
        } catch (RuntimeException ex) {
            storageService.deleteQuietlyIfExists(pdfRef);
            storageService.deleteQuietlyIfExists(sourceRef);
            throw ex;
        }
    }

    /**
     * Append a new FILE-backed DRAFT version (versionNo + 1) by uploading a PDF, image, or Word document.
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractTemplateVersion createDraftVersionFromFile(
            Long templateId,
            String changeSummary,
            MultipartFile file
    ) {
        Long orgId = OrgContext.requireOrgId();
        ContractTemplate template = requireOrgTemplate(templateId, orgId);

        ContractTemplateVersion latest = templateVersionMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getTemplateId, templateId)
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        int nextVersionNo = (latest == null || latest.getVersionNo() == null)
                ? CommonConstants.INITIAL_VERSION_NO
                : latest.getVersionNo() + 1;

        DocumentConvertService.NormalizedTemplateFile normalized = documentConvertService.normalizeToPdf(file);
        String pdfRef = null;
        String sourceRef = null;
        try {
            pdfRef = storageService.writeTemplatePdfRef(
                    orgId,
                    template.getTemplateCode(),
                    nextVersionNo,
                    normalized.pdfBytes()
            );
            if (!"pdf".equalsIgnoreCase(normalized.extension())) {
                sourceRef = storageService.writeTemplateSourceRef(
                        orgId,
                        template.getTemplateCode(),
                        nextVersionNo,
                        normalized.extension(),
                        normalized.sourceBytes()
                );
            }
            String fileHash = Sha256Utils.sha256Hex(normalized.pdfBytes());

            // Insert draft file version and bump template latest version number
            LocalDateTime now = LocalDateTime.now();
            ContractTemplateVersion version = new ContractTemplateVersion();
            version.setTemplateId(templateId);
            version.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
            version.setOrgId(orgId);
            version.setOwnerUserId(null);
            version.setVersionNo(nextVersionNo);
            version.setContentHtml("");
            version.setSourceType(ContractWorkflowConstants.TEMPLATE_SOURCE_FILE);
            version.setSourceFileName(normalized.originalFileName());
            version.setSourceFilePath(sourceRef != null ? sourceRef : pdfRef);
            version.setSignFieldsJson("[]");
            version.setTemplateFileName(storageService.extractFileName(pdfRef));
            version.setTemplateFilePath(pdfRef);
            version.setTemplateFileHash(fileHash);
            version.setChangeSummary(
                    StringUtils.hasText(changeSummary) ? changeSummary.trim() : "上传合同文件修订版本"
            );
            version.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT);
            version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            version.setCreatedAt(now);
            templateVersionMapper.insert(version);

            template.setLatestVersionNo(nextVersionNo);
            template.setUpdatedAt(now);
            templateMapper.updateById(template);
            return version;
        } catch (RuntimeException ex) {
            storageService.deleteQuietlyIfExists(pdfRef);
            storageService.deleteQuietlyIfExists(sourceRef);
            throw ex;
        }
    }

    /**
     * Save or update normalized signature/seal box coordinates on a DRAFT FILE template version.
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractTemplateVersion saveSignFields(
            Long templateId,
            Long versionId,
            List<SignFieldDTO> signFields
    ) {
        Long orgId = OrgContext.requireOrgId();
        requireOrgTemplate(templateId, orgId);
        ContractTemplateVersion version = requireOrgTemplateVersion(templateId, versionId, orgId);

        if (!ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT.equals(version.getPublishStatus())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "已发布的模板版本已锁定，不允许修改签名框位置"
            );
        }
        if (!StringUtils.hasText(version.getTemplateFilePath())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "当前模板版本尚未关联可框选的 PDF 文件");
        }

        byte[] pdfBytes = storageService.readVersionPdf(version.getTemplateFilePath());
        int totalPages = pdfStampService.getPageCount(pdfBytes);

        // Normalize and validate every field rectangle against actual PDF page count
        List<SignFieldDTO> normalized = signFields == null ? Collections.emptyList() : signFields;
        Set<String> seenIds = new HashSet<>();
        for (SignFieldDTO field : normalized) {
            field.validate(totalPages);
            field.setFieldType(field.getFieldType().trim().toUpperCase());
            if (!StringUtils.hasText(field.getFieldId())) {
                field.setFieldId(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
            }
            if (!seenIds.add(field.getFieldId())) {
                field.setFieldId(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                seenIds.add(field.getFieldId());
            }
            if (field.getRequired() == null) {
                field.setRequired(ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN.equals(field.getFieldType()));
            }
        }

        try {
            version.setSignFieldsJson(objectMapper.writeValueAsString(normalized));
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "序列化签名框坐标失败", ex);
        }
        templateVersionMapper.updateById(version);
        return version;
    }

    /**
     * Append a new DRAFT version (versionNo + 1) to an existing organization template.
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractTemplateVersion createDraftVersion(Long templateId, TemplateVersionCreateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        ContractTemplate template = requireOrgTemplate(templateId, orgId);

        ContractTemplateVersion latest = templateVersionMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getTemplateId, templateId)
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        int nextVersionNo = (latest == null || latest.getVersionNo() == null)
                ? CommonConstants.INITIAL_VERSION_NO
                : latest.getVersionNo() + 1;

        // Insert new immutable draft snapshot row
        LocalDateTime now = LocalDateTime.now();
        ContractTemplateVersion version = new ContractTemplateVersion();
        version.setTemplateId(templateId);
        version.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        version.setOrgId(orgId);
        version.setOwnerUserId(null);
        version.setVersionNo(nextVersionNo);
        version.setContentHtml(request.getContentHtml());
        version.setVariablesSchema(request.getVariablesSchema());
        version.setChangeSummary(request.getChangeSummary());
        version.setSourceType(ContractWorkflowConstants.TEMPLATE_SOURCE_HTML);
        version.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT);
        version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        version.setCreatedAt(now);
        templateVersionMapper.insert(version);

        template.setLatestVersionNo(nextVersionNo);
        template.setUpdatedAt(now);
        templateMapper.updateById(template);
        return version;
    }

    /**
     * Publish a DRAFT template version by rendering an immutable PDF, hashing disk bytes, and anchoring on chain.
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractTemplateVersion publishVersion(Long templateId, Long versionId, Long operatorUserId) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        ContractTemplate template = requireOrgTemplate(templateId, orgId);
        ContractTemplateVersion version = requireOrgTemplateVersion(templateId, versionId, orgId);

        if (!ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT.equals(version.getPublishStatus())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Only DRAFT template versions can be published; current status=" + version.getPublishStatus()
            );
        }

        boolean isFileTemplate = ContractWorkflowConstants.TEMPLATE_SOURCE_FILE.equals(version.getSourceType());
        String persistedRef;
        byte[] publishedPdfBytes;
        boolean newlyWrittenPdf = false;
        if (isFileTemplate) {
            // Require at least one EMPLOYEE_SIGN box before locking and anchoring uploaded template PDF
            List<SignFieldDTO> fields = parseSignFields(version.getSignFieldsJson());
            boolean hasEmployeeSignBox = fields.stream()
                    .anyMatch(f -> ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN.equalsIgnoreCase(f.getFieldType()));
            if (!hasEmployeeSignBox) {
                throw new BusinessException(
                        ResultCode.BAD_REQUEST,
                        "发布前请至少在模板 PDF 上框选 1 个「员工手写签名」区域"
                );
            }
            if (!StringUtils.hasText(version.getTemplateFilePath())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "模板 PDF 文件路径缺失");
            }
            persistedRef = version.getTemplateFilePath();
            publishedPdfBytes = storageService.readVersionPdf(persistedRef);
        } else {
            // Render template snapshot PDF and persist immutably before computing SHA-256
            publishedPdfBytes = pdfStampService.generateTemplatePdf(
                    template.getTemplateCode(),
                    template.getTemplateName(),
                    version.getVersionNo(),
                    version.getContentHtml(),
                    version.getVariablesSchema(),
                    version.getChangeSummary()
            );
            persistedRef = storageService.writeTemplatePdfRef(
                    orgId,
                    template.getTemplateCode(),
                    version.getVersionNo(),
                    publishedPdfBytes
            );
            newlyWrittenPdf = true;
        }

        try {
            String fileHash = Sha256Utils.sha256Hex(publishedPdfBytes);
            version.setTemplateFileName(storageService.extractFileName(persistedRef));
            version.setTemplateFilePath(persistedRef);
            version.setTemplateFileHash(fileHash);
            templateVersionMapper.updateById(version);

            // Anchor published template snapshot onto blockchain
            EvidenceAnchorResponse anchorResponse = blockchainEvidenceService.anchorTemplateVersion(
                    orgId,
                    version.getId(),
                    template.getTemplateCode(),
                    version.getVersionNo(),
                    fileHash,
                    operatorUserId
            );

            // Mark any prior PUBLISHED versions for this template as SUPERSEDED
            List<ContractTemplateVersion> priorPublished = templateVersionMapper.selectList(
                    new LambdaQueryWrapper<ContractTemplateVersion>()
                            .eq(ContractTemplateVersion::getTemplateId, templateId)
                            .eq(ContractTemplateVersion::getOrgId, orgId)
                            .eq(ContractTemplateVersion::getPublishStatus, ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED)
                            .ne(ContractTemplateVersion::getId, version.getId())
            );
            if (priorPublished != null) {
                for (ContractTemplateVersion prior : priorPublished) {
                    prior.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_SUPERSEDED);
                    templateVersionMapper.updateById(prior);
                }
            }

            // Transition target version to PUBLISHED and CONFIRMED
            LocalDateTime now = LocalDateTime.now();
            version.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED);
            version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
            version.setChainEvidenceId(anchorResponse.getEvidenceId());
            version.setPublishedByMemberId(memberId);
            version.setPublishedAt(now);
            templateVersionMapper.updateById(version);

            template.setUpdatedAt(now);
            templateMapper.updateById(template);

            notifyTemplateCreator(template, version, orgId, operatorUserId);
            return version;
        } catch (RuntimeException ex) {
            if (newlyWrittenPdf) {
                storageService.deleteQuietlyIfExists(persistedRef);
            }
            throw ex;
        }
    }

    /**
     * Parse persisted sign_fields_json into validated SignFieldDTO items.
     */
    private List<SignFieldDTO> parseSignFields(String signFieldsJson) {
        if (!StringUtils.hasText(signFieldsJson)) {
            return Collections.emptyList();
        }
        try {
            List<SignFieldDTO> parsed = objectMapper.readValue(
                    signFieldsJson,
                    new TypeReference<List<SignFieldDTO>>() {
                    }
            );
            return parsed != null ? parsed : Collections.emptyList();
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "签名框配置 JSON 格式无效", ex);
        }
    }

    /**
     * List templates strictly belonging to the active organization.
     */
    public List<ContractTemplate> listTemplates() {
        Long orgId = OrgContext.requireOrgId();
        List<ContractTemplate> templates = templateMapper.selectList(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
                        .orderByDesc(ContractTemplate::getCreatedAt)
                        .last(CommonConstants.LIMIT_MAX_LIST_SQL)
        );
        return templates != null ? templates : Collections.emptyList();
    }

    /**
     * Fetch template header and visible versions scoped to the active organization.
     */
    public TemplateDetailResponse getTemplateDetail(Long templateId) {
        Long orgId = OrgContext.requireOrgId();
        ContractTemplate template = requireOrgTemplate(templateId, orgId);
        List<ContractTemplateVersion> versions = listVisibleVersions(templateId, orgId);
        ContractTemplateVersion latest = versions.isEmpty() ? null : versions.get(0);

        return TemplateDetailResponse.builder()
                .template(template)
                .latestVersion(latest)
                .versions(versions)
                .build();
    }

    /**
     * List versions of a template, hiding DRAFT rows when caller lacks template:draft permission.
     */
    public List<ContractTemplateVersion> listVersions(Long templateId) {
        Long orgId = OrgContext.requireOrgId();
        requireOrgTemplate(templateId, orgId);
        return listVisibleVersions(templateId, orgId);
    }

    /**
     * Read immutable PDF bytes of a published/superseded template version scoped to active organization.
     */
    public byte[] downloadVersionPdf(Long templateId, Long versionId) {
        Long orgId = OrgContext.requireOrgId();
        requireOrgTemplate(templateId, orgId);
        ContractTemplateVersion version = requireOrgTemplateVersion(templateId, versionId, orgId);

        if (ContractWorkflowConstants.TEMPLATE_PUBLISH_DRAFT.equals(version.getPublishStatus())
                && !OrgContext.hasPermission(PermissionConstants.TEMPLATE_DRAFT)) {
            throw new BusinessException(ResultCode.PERMISSION_DENIED, "Draft template versions are not visible");
        }
        if (version.getTemplateFilePath() == null || version.getTemplateFilePath().isBlank()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Template version PDF has not been published yet");
        }

        return storageService.readVersionPdf(version.getTemplateFilePath());
    }

    /**
     * Load a template header strictly matching orgId or throw NOT_FOUND.
     */
    private ContractTemplate requireOrgTemplate(Long templateId, Long orgId) {
        ContractTemplate template = templateMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getId, templateId)
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
        );
        if (template == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract template not found: " + templateId);
        }
        return template;
    }

    /**
     * Load a template version strictly matching templateId and orgId or throw NOT_FOUND.
     */
    private ContractTemplateVersion requireOrgTemplateVersion(Long templateId, Long versionId, Long orgId) {
        ContractTemplateVersion version = templateVersionMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getId, versionId)
                        .eq(ContractTemplateVersion::getTemplateId, templateId)
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Template version not found: " + versionId);
        }
        return version;
    }

    /**
     * Query template versions visible to the current member based on template:draft permission.
     */
    private List<ContractTemplateVersion> listVisibleVersions(Long templateId, Long orgId) {
        LambdaQueryWrapper<ContractTemplateVersion> wrapper = new LambdaQueryWrapper<ContractTemplateVersion>()
                .eq(ContractTemplateVersion::getTemplateId, templateId)
                .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .eq(ContractTemplateVersion::getOrgId, orgId)
                .orderByDesc(ContractTemplateVersion::getVersionNo);

        // Hide DRAFT versions from members without template:draft permission
        if (!OrgContext.hasPermission(PermissionConstants.TEMPLATE_DRAFT)) {
            wrapper.in(
                    ContractTemplateVersion::getPublishStatus,
                    List.of(
                            ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED,
                            ContractWorkflowConstants.TEMPLATE_PUBLISH_SUPERSEDED
                    )
            );
        }

        List<ContractTemplateVersion> versions = templateVersionMapper.selectList(wrapper);
        return versions != null ? versions : Collections.emptyList();
    }

    /**
     * Notify the original template creator when a version is published and anchored.
     */
    private void notifyTemplateCreator(
            ContractTemplate template,
            ContractTemplateVersion version,
            Long orgId,
            Long operatorUserId
    ) {
        if (template.getCreatedByMemberId() == null) {
            return;
        }
        OrgMember creator = orgMemberMapper.selectById(template.getCreatedByMemberId());
        if (creator == null || creator.getUserId() == null || Objects.equals(creator.getUserId(), operatorUserId)) {
            return;
        }
        String tplName = StringUtils.hasText(template.getTemplateName())
                ? template.getTemplateName()
                : template.getTemplateCode();
        notificationService.sendAsync(
                creator.getUserId(),
                orgId,
                null,
                ContractWorkflowConstants.NOTIFY_BIZ_TEMPLATE_PUBLISHED,
                version.getId(),
                "/contracts",
                "合同原件新版本已发布",
                "原件《" + tplName + "》（" + template.getTemplateCode() + "）v" + version.getVersionNo() + " 已发布并上链锚定。"
        );
    }
}
