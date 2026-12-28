package com.lxr.gdap.module.personal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import com.lxr.gdap.module.contract.entity.ContractTemplate;
import com.lxr.gdap.module.contract.entity.ContractTemplateVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractTemplateMapper;
import com.lxr.gdap.module.contract.mapper.ContractTemplateVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.contract.service.DocumentConvertService;
import com.lxr.gdap.module.personal.dto.PersonalTemplateDTO;
import com.lxr.gdap.module.personal.dto.PersonalTemplateUpdateRequest;
import com.lxr.gdap.module.sign.service.PdfStampService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Service managing user-owned personal contract templates isolated from enterprise org templates and blockchain anchoring.
 */
@Service
public class PersonalTemplateService {

    private static final String PERSONAL_TEMPLATE_PREFIX = "PTPL-";
    private static final String DEFAULT_CHANGE_SUMMARY = "个人合同模板初始版本";
    private static final int MAX_TEMPLATE_NAME_LENGTH = 128;
    private static final int MAX_CATEGORY_LENGTH = 64;
    private static final int MAX_CHANGE_SUMMARY_LENGTH = 500;
    private static final int MAX_CODE_ATTEMPTS = 5;

    private final ContractTemplateMapper templateMapper;
    private final ContractTemplateVersionMapper templateVersionMapper;
    private final LaborContractMapper contractMapper;
    private final DocumentConvertService documentConvertService;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final ObjectMapper objectMapper;

    /**
     * Construct personal template service with required mappers and document collaborators.
     */
    public PersonalTemplateService(
            ContractTemplateMapper templateMapper,
            ContractTemplateVersionMapper templateVersionMapper,
            LaborContractMapper contractMapper,
            DocumentConvertService documentConvertService,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            ObjectMapper objectMapper
    ) {
        this.templateMapper         = templateMapper;
        this.templateVersionMapper  = templateVersionMapper;
        this.contractMapper         = contractMapper;
        this.documentConvertService = documentConvertService;
        this.pdfStampService        = pdfStampService;
        this.storageService         = storageService;
        this.objectMapper           = objectMapper;
    }

    /**
     * Container holding validated personal sign field boxes, serialized JSON, and Party A/B targets.
     */
    public record ValidatedSignFields(
            List<SignFieldDTO> fields,
            String normalizedJson,
            SignFieldDTO partyAField,
            SignFieldDTO partyBField
    ) {
    }

    /**
     * Container holding a personal template snapshot and PDF bytes resolved for contract creation.
     */
    public record PersonalTemplateResolved(
            ContractTemplate template,
            ContractTemplateVersion version,
            byte[] pdfBytes,
            int pageCount,
            String defaultSignFieldsJson
    ) {
    }

    /**
     * List personal templates owned by the user with optional category and keyword filtering plus batched usage counts.
     */
    public List<PersonalTemplateDTO> listTemplates(Long userId, String category, String keyword) {
        Long ownerUserId = requireUserId(userId);

        LambdaQueryWrapper<ContractTemplate> wrapper = new LambdaQueryWrapper<ContractTemplate>()
                .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                .isNull(ContractTemplate::getOrgId)
                .eq(ContractTemplate::getOwnerUserId, ownerUserId)
                .eq(ContractTemplate::getDeleted, CommonConstants.DELETED_NO)
                .orderByDesc(ContractTemplate::getUpdatedAt)
                .orderByDesc(ContractTemplate::getId);

        if (StringUtils.hasText(category)) {
            wrapper.eq(ContractTemplate::getCategory, category.trim());
        }

        if (StringUtils.hasText(keyword)) {
            String term = keyword.trim();
            wrapper.and(w -> w
                    .like(ContractTemplate::getTemplateName, term)
                    .or()
                    .like(ContractTemplate::getTemplateCode, term)
            );
        }

        List<ContractTemplate> templates = templateMapper.selectList(wrapper);
        if (templates == null || templates.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> templateIds = new ArrayList<>(templates.size());
        for (ContractTemplate template : templates) {
            templateIds.add(template.getId());
        }

        // Batch-load latest version snapshots and contract usage counts to avoid N+1 queries
        Map<Long, ContractTemplateVersion> latestVersionMap = loadLatestVersionsByTemplateIds(templateIds, ownerUserId);
        Map<Long, Long> usageCountMap = batchCountTemplateUsage(templateIds);

        List<PersonalTemplateDTO> results = new ArrayList<>(templates.size());
        for (ContractTemplate template : templates) {
            ContractTemplateVersion version = latestVersionMap.get(template.getId());
            long usageCount = usageCountMap.getOrDefault(template.getId(), 0L);
            results.add(buildTemplateDTO(template, version, usageCount));
        }
        return results;
    }

    /**
     * Retrieve a single personal template owned by the user together with its contract usage count.
     */
    public PersonalTemplateDTO getTemplate(Long templateId, Long userId) {
        Long ownerUserId = requireUserId(userId);
        ContractTemplate template = requirePersonalTemplate(templateId, ownerUserId);
        ContractTemplateVersion version = requireLatestPersonalVersion(template.getId(), ownerUserId);
        long usageCount = countTemplateUsage(template.getId());
        return buildTemplateDTO(template, version, usageCount);
    }

    /**
     * Upload a file, validate personal signature boxes against its PDF page count, and persist a published personal template.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalTemplateDTO createTemplate(
            MultipartFile file,
            String templateName,
            String category,
            String signFieldsJson,
            String changeSummary,
            Long userId
    ) {
        Long ownerUserId = requireUserId(userId);
        String safeName = validateTemplateName(templateName);
        String safeCategory = normalizeCategory(category);
        String safeSummary = normalizeChangeSummary(changeSummary);

        // Normalize uploaded file to PDF and validate required Party A/B boxes before storing anything
        DocumentConvertService.NormalizedTemplateFile normalized = documentConvertService.normalizeToPdf(file);
        ValidatedSignFields validated = validateAndNormalizePersonalSignFields(signFieldsJson, normalized.pageCount());

        return createTemplateFromNormalized(
                normalized,
                safeName,
                safeCategory,
                validated.normalizedJson(),
                safeSummary,
                ownerUserId
        );
    }

    /**
     * Persist a personal template directly from an already normalized PDF payload without reconverting the source file.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalTemplateDTO createTemplateFromNormalized(
            DocumentConvertService.NormalizedTemplateFile normalized,
            String templateName,
            String category,
            String normalizedSignFieldsJson,
            String changeSummary,
            Long userId
    ) {
        List<String> localWrittenRefs = new ArrayList<>();
        try {
            return createTemplateFromNormalized(
                    normalized,
                    templateName,
                    category,
                    normalizedSignFieldsJson,
                    changeSummary,
                    userId,
                    localWrittenRefs
            );
        } catch (RuntimeException ex) {
            cleanupWrittenRefs(localWrittenRefs);
            throw ex;
        }
    }

    /**
     * Persist a personal template from normalized bytes and register written storage refs with the caller for rollback cleanup.
     */
    PersonalTemplateDTO createTemplateFromNormalized(
            DocumentConvertService.NormalizedTemplateFile normalized,
            String templateName,
            String category,
            String normalizedSignFieldsJson,
            String changeSummary,
            Long userId,
            List<String> callerWrittenRefs
    ) {
        Long ownerUserId = requireUserId(userId);
        if (normalized == null || normalized.pdfBytes() == null || normalized.pdfBytes().length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板 PDF 内容不能为空");
        }

        String safeName = validateTemplateName(templateName);
        String safeCategory = normalizeCategory(category);
        String safeSummary = normalizeChangeSummary(changeSummary);
        ValidatedSignFields validated = validateAndNormalizePersonalSignFields(
                normalizedSignFieldsJson,
                normalized.pageCount()
        );

        String templateCode = generateUniqueTemplateCode(ownerUserId);
        List<String> createdRefs = new ArrayList<>();
        try {
            // Store immutable PDF and optional non-PDF source backup under user-scoped private path
            String pdfRef = storageService.writePersonalTemplatePdfRef(
                    ownerUserId,
                    templateCode,
                    CommonConstants.INITIAL_VERSION_NO,
                    normalized.pdfBytes()
            );
            createdRefs.add(pdfRef);

            String sourceRef = null;
            if (!"pdf".equalsIgnoreCase(normalized.extension()) && normalized.sourceBytes() != null) {
                sourceRef = storageService.writePersonalTemplateSourceRef(
                        ownerUserId,
                        templateCode,
                        CommonConstants.INITIAL_VERSION_NO,
                        normalized.extension(),
                        normalized.sourceBytes()
                );
                createdRefs.add(sourceRef);
            }

            // Compute SHA-256 hash and mark personal template v1 directly PUBLISHED without blockchain anchoring
            String fileHash = Sha256Utils.sha256Hex(normalized.pdfBytes());
            LocalDateTime now = LocalDateTime.now();

            ContractTemplate template = new ContractTemplate();
            template.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            template.setOrgId(null);
            template.setOwnerUserId(ownerUserId);
            template.setTemplateCode(templateCode);
            template.setTemplateName(safeName);
            template.setCategory(safeCategory);
            template.setLatestVersionNo(CommonConstants.INITIAL_VERSION_NO);
            template.setStatus(CommonConstants.STATUS_ENABLED);
            template.setCreatedByMemberId(null);
            template.setCreatedAt(now);
            template.setUpdatedAt(now);
            template.setDeleted(CommonConstants.DELETED_NO);
            templateMapper.insert(template);

            ContractTemplateVersion version = new ContractTemplateVersion();
            version.setTemplateId(template.getId());
            version.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            version.setOrgId(null);
            version.setOwnerUserId(ownerUserId);
            version.setVersionNo(CommonConstants.INITIAL_VERSION_NO);
            version.setContentHtml("");
            version.setSourceType(ContractWorkflowConstants.TEMPLATE_SOURCE_FILE);
            version.setSourceFileName(normalized.originalFileName());
            version.setSourceFilePath(sourceRef != null ? sourceRef : pdfRef);
            version.setSignFieldsJson(validated.normalizedJson());
            version.setTemplateFileName(storageService.extractFileName(pdfRef));
            version.setTemplateFilePath(pdfRef);
            version.setTemplateFileHash(fileHash);
            version.setChangeSummary(safeSummary);
            version.setPublishStatus(ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED);
            version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            version.setChainEvidenceId(null);
            version.setPublishedByMemberId(null);
            version.setPublishedAt(now);
            version.setCreatedAt(now);
            templateVersionMapper.insert(version);

            // Transfer ref ownership to caller only after DB inserts succeed so later failures can clean up too
            callerWrittenRefs.addAll(createdRefs);
            return buildTemplateDTO(template, version, 0L);
        } catch (RuntimeException ex) {
            cleanupWrittenRefs(createdRefs);
            throw ex;
        }
    }

    /**
     * Update personal template name, category, and/or default signature box configuration without affecting existing contracts.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalTemplateDTO updateTemplate(
            Long templateId,
            PersonalTemplateUpdateRequest request,
            Long userId
    ) {
        Long ownerUserId = requireUserId(userId);
        if (request == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "更新参数不能为空");
        }

        ContractTemplate template = requirePersonalTemplate(templateId, ownerUserId);
        ContractTemplateVersion version = requireLatestPersonalVersion(template.getId(), ownerUserId);

        if (request.getTemplateName() != null) {
            template.setTemplateName(validateTemplateName(request.getTemplateName()));
        }

        if (request.getCategory() != null && StringUtils.hasText(request.getCategory())) {
            template.setCategory(normalizeCategory(request.getCategory()));
        }

        // Validate updated signature boxes against the stored PDF page count before persisting
        if (request.getSignFieldsJson() != null) {
            if (!StringUtils.hasText(version.getTemplateFilePath())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "模板 PDF 文件路径缺失");
            }

            byte[] pdfBytes = storageService.readVersionPdf(version.getTemplateFilePath());
            int pageCount = pdfStampService.getPageCount(pdfBytes);
            ValidatedSignFields validated = validateAndNormalizePersonalSignFields(
                    request.getSignFieldsJson(),
                    pageCount
            );
            version.setSignFieldsJson(validated.normalizedJson());
            templateVersionMapper.updateById(version);
        }

        template.setUpdatedAt(LocalDateTime.now());
        templateMapper.updateById(template);

        long usageCount = countTemplateUsage(template.getId());
        return buildTemplateDTO(template, version, usageCount);
    }

    /**
     * Logically delete a personal template owned by the user without impacting contracts already created from it.
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteTemplate(Long templateId, Long userId) {
        Long ownerUserId = requireUserId(userId);
        ContractTemplate template = requirePersonalTemplate(templateId, ownerUserId);
        templateMapper.deleteById(template.getId());
    }

    /**
     * Read raw PDF bytes for a personal template owned by the user.
     */
    public byte[] downloadTemplatePdf(Long templateId, Long userId) {
        Long ownerUserId = requireUserId(userId);
        ContractTemplate template = requirePersonalTemplate(templateId, ownerUserId);
        ContractTemplateVersion version = requireLatestPersonalVersion(template.getId(), ownerUserId);

        if (!StringUtils.hasText(version.getTemplateFilePath())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模板 PDF 文件不存在");
        }

        return storageService.readVersionPdf(version.getTemplateFilePath());
    }

    /**
     * Load a personal template snapshot, its PDF bytes, page count, and default signature boxes for contract creation.
     */
    public PersonalTemplateResolved resolveForContractCreate(Long templateId, Long userId) {
        Long ownerUserId = requireUserId(userId);
        ContractTemplate template = requirePersonalTemplate(templateId, ownerUserId);
        ContractTemplateVersion version = requireLatestPersonalVersion(template.getId(), ownerUserId);

        if (!StringUtils.hasText(version.getTemplateFilePath())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模板 PDF 文件不存在");
        }

        byte[] pdfBytes = storageService.readVersionPdf(version.getTemplateFilePath());
        int pageCount = pdfStampService.getPageCount(pdfBytes);
        if (pageCount <= 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板 PDF 不包含任何有效页面");
        }

        return new PersonalTemplateResolved(
                template,
                version,
                pdfBytes,
                pageCount,
                version.getSignFieldsJson()
        );
    }

    /**
     * Validate, normalize, and serialize personal signature box JSON ensuring both Party A and Party B zones exist.
     */
    public ValidatedSignFields validateAndNormalizePersonalSignFields(String signFieldsJson, int pageCount) {
        if (!StringUtils.hasText(signFieldsJson)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请配置甲乙双方签署区坐标");
        }

        List<SignFieldDTO> fields = parseSignFields(signFieldsJson);
        if (fields.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "签署区配置不能为空");
        }

        Set<String> seenIds = new HashSet<>();
        for (SignFieldDTO field : fields) {
            if (field == null) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "签署区配置项不能为空");
            }

            field.validate(pageCount);
            field.setFieldType(field.getFieldType().trim().toUpperCase(Locale.ROOT));

            if (!StringUtils.hasText(field.getFieldId()) || !seenIds.add(field.getFieldId())) {
                String generatedId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                field.setFieldId(generatedId);
                seenIds.add(generatedId);
            }

            if (field.getRequired() == null) {
                field.setRequired(Boolean.TRUE);
            }
        }

        SignFieldDTO partyAField = findPersonalSignField(
                fields,
                ContractWorkflowConstants.SIGN_FIELD_PARTY_A,
                ContractWorkflowConstants.SIGN_FIELD_COMPANY_SEAL
        );
        SignFieldDTO partyBField = findPersonalSignField(
                fields,
                ContractWorkflowConstants.SIGN_FIELD_PARTY_B,
                ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN
        );

        if (partyAField == null || partyBField == null) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "个人合同必须同时配置甲方签署区（PARTY_A_SIGN）和乙方签署区（PARTY_B_SIGN）"
            );
        }

        String normalizedJson;
        try {
            normalizedJson = objectMapper.writeValueAsString(fields);
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "序列化签署区配置失败", ex);
        }

        return new ValidatedSignFields(fields, normalizedJson, partyAField, partyBField);
    }

    /**
     * Locate a sign field matching the primary personal field type or legacy fallback type.
     */
    public SignFieldDTO findPersonalSignField(
            List<SignFieldDTO> fields,
            String primaryType,
            String fallbackType
    ) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }

        for (SignFieldDTO field : fields) {
            if (field != null
                    && field.getFieldType() != null
                    && primaryType.equalsIgnoreCase(field.getFieldType().trim())) {
                return field;
            }
        }

        for (SignFieldDTO field : fields) {
            if (field != null
                    && field.getFieldType() != null
                    && fallbackType.equalsIgnoreCase(field.getFieldType().trim())) {
                return field;
            }
        }
        return null;
    }

    /**
     * Require a non-null authenticated user ID.
     */
    private Long requireUserId(Long userId) {
        if (userId == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "未登录或用户身份无效");
        }
        return userId;
    }

    /**
     * Load a non-deleted personal template strictly scoped to the owning user.
     */
    private ContractTemplate requirePersonalTemplate(Long templateId, Long ownerUserId) {
        ContractTemplate template = templateMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getId, templateId)
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(ContractTemplate::getOrgId)
                        .eq(ContractTemplate::getOwnerUserId, ownerUserId)
                        .eq(ContractTemplate::getDeleted, CommonConstants.DELETED_NO)
        );
        if (template == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "个人模板不存在或无权访问");
        }
        return template;
    }

    /**
     * Load the latest version snapshot of a personal template strictly scoped to the owning user.
     */
    private ContractTemplateVersion requireLatestPersonalVersion(Long templateId, Long ownerUserId) {
        ContractTemplateVersion version = templateVersionMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getTemplateId, templateId)
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(ContractTemplateVersion::getOrgId)
                        .eq(ContractTemplateVersion::getOwnerUserId, ownerUserId)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "个人模板版本不存在");
        }
        return version;
    }

    /**
     * Batch-load the highest-numbered version record for each supplied personal template ID.
     */
    private Map<Long, ContractTemplateVersion> loadLatestVersionsByTemplateIds(
            List<Long> templateIds,
            Long ownerUserId
    ) {
        List<ContractTemplateVersion> versions = templateVersionMapper.selectList(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(ContractTemplateVersion::getOrgId)
                        .eq(ContractTemplateVersion::getOwnerUserId, ownerUserId)
                        .in(ContractTemplateVersion::getTemplateId, templateIds)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
        );

        Map<Long, ContractTemplateVersion> latestMap = new HashMap<>();
        if (versions == null) {
            return latestMap;
        }

        for (ContractTemplateVersion version : versions) {
            latestMap.putIfAbsent(version.getTemplateId(), version);
        }
        return latestMap;
    }

    /**
     * Batch-count non-deleted personal contracts referencing each template ID in a single aggregate query.
     */
    private Map<Long, Long> batchCountTemplateUsage(List<Long> templateIds) {
        if (templateIds == null || templateIds.isEmpty()) {
            return Collections.emptyMap();
        }

        QueryWrapper<LaborContract> query = new QueryWrapper<LaborContract>()
                .select("template_id", "COUNT(1) AS usage_count")
                .eq("scope_type", ContractWorkflowConstants.SCOPE_PERSONAL)
                .isNull("org_id")
                .in("template_id", templateIds)
                .eq("deleted", CommonConstants.DELETED_NO)
                .groupBy("template_id");

        List<Map<String, Object>> rows = contractMapper.selectMaps(query);
        Map<Long, Long> counts = new HashMap<>();
        if (rows == null) {
            return counts;
        }

        for (Map<String, Object> row : rows) {
            Object idValue = getIgnoreCase(row, "template_id");
            Object countValue = getIgnoreCase(row, "usage_count");
            if (idValue instanceof Number idNum && countValue instanceof Number countNum) {
                counts.put(idNum.longValue(), countNum.longValue());
            }
        }
        return counts;
    }

    /**
     * Count non-deleted personal contracts referencing a single template ID.
     */
    private long countTemplateUsage(Long templateId) {
        Long count = contractMapper.selectCount(
                new LambdaQueryWrapper<LaborContract>()
                        .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(LaborContract::getOrgId)
                        .eq(LaborContract::getTemplateId, templateId)
                        .eq(LaborContract::getDeleted, CommonConstants.DELETED_NO)
        );
        return count != null ? count : 0L;
    }

    /**
     * Map personal template header, version snapshot, and usage count into a response DTO.
     */
    private PersonalTemplateDTO buildTemplateDTO(
            ContractTemplate template,
            ContractTemplateVersion version,
            long usageCount
    ) {
        String signFieldsJson = version != null ? version.getSignFieldsJson() : "[]";
        int signFieldCount = countSignFields(signFieldsJson);

        return PersonalTemplateDTO.builder()
                .id(template.getId())
                .templateCode(template.getTemplateCode())
                .templateName(template.getTemplateName())
                .category(template.getCategory())
                .versionId(version != null ? version.getId() : null)
                .versionNo(version != null ? version.getVersionNo() : template.getLatestVersionNo())
                .sourceFileName(version != null ? version.getSourceFileName() : null)
                .templateFileHash(version != null ? version.getTemplateFileHash() : null)
                .signFieldsJson(signFieldsJson)
                .signFieldCount(signFieldCount)
                .usageCount(usageCount)
                .createdAt(template.getCreatedAt())
                .updatedAt(template.getUpdatedAt())
                .build();
    }

    /**
     * Generate a PTPL-prefixed code unique among the user's active personal templates.
     */
    private String generateUniqueTemplateCode(Long ownerUserId) {
        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String candidate = PERSONAL_TEMPLATE_PREFIX
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
            Long exists = templateMapper.selectCount(
                    new LambdaQueryWrapper<ContractTemplate>()
                            .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                            .isNull(ContractTemplate::getOrgId)
                            .eq(ContractTemplate::getOwnerUserId, ownerUserId)
                            .eq(ContractTemplate::getTemplateCode, candidate)
                            .eq(ContractTemplate::getDeleted, CommonConstants.DELETED_NO)
            );
            if (exists == null || exists == 0L) {
                return candidate;
            }
        }
        throw new BusinessException(ResultCode.INTERNAL_ERROR, "生成个人模板编码失败，请重试");
    }

    /**
     * Validate and trim a required personal template name.
     */
    private String validateTemplateName(String templateName) {
        if (!StringUtils.hasText(templateName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板名称不能为空");
        }

        String trimmed = templateName.trim();
        if (trimmed.length() > MAX_TEMPLATE_NAME_LENGTH) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板名称不能超过128字");
        }
        return trimmed;
    }

    /**
     * Normalize an optional personal template category defaulting to OTHER.
     */
    private String normalizeCategory(String category) {
        if (!StringUtils.hasText(category)) {
            return ContractWorkflowConstants.CONTRACT_TYPE_OTHER;
        }

        String trimmed = category.trim();
        if (trimmed.length() > MAX_CATEGORY_LENGTH) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "模板分类不能超过64字");
        }
        return trimmed;
    }

    /**
     * Normalize an optional personal template change summary.
     */
    private String normalizeChangeSummary(String changeSummary) {
        if (!StringUtils.hasText(changeSummary)) {
            return DEFAULT_CHANGE_SUMMARY;
        }

        String trimmed = changeSummary.trim();
        if (trimmed.length() > MAX_CHANGE_SUMMARY_LENGTH) {
            return trimmed.substring(0, MAX_CHANGE_SUMMARY_LENGTH);
        }
        return trimmed;
    }

    /**
     * Deserialize sign fields JSON into a list of SignFieldDTO objects.
     */
    private List<SignFieldDTO> parseSignFields(String signFieldsJson) {
        if (!StringUtils.hasText(signFieldsJson)) {
            return Collections.emptyList();
        }

        try {
            List<SignFieldDTO> parsed = objectMapper.readValue(signFieldsJson, new TypeReference<>() {
            });
            return parsed != null ? parsed : Collections.emptyList();
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "签署区 JSON 格式无效", ex);
        }
    }

    /**
     * Count sign field entries safely from persisted JSON.
     */
    private int countSignFields(String signFieldsJson) {
        if (!StringUtils.hasText(signFieldsJson)) {
            return 0;
        }

        try {
            List<SignFieldDTO> parsed = objectMapper.readValue(signFieldsJson, new TypeReference<>() {
            });
            return parsed != null ? parsed.size() : 0;
        } catch (Exception ex) {
            return 0;
        }
    }

    /**
     * Read a map column value ignoring key casing across JDBC drivers.
     */
    private Object getIgnoreCase(Map<String, Object> row, String key) {
        if (row == null || key == null) {
            return null;
        }
        if (row.containsKey(key)) {
            return row.get(key);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null && key.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Delete freshly written storage objects best-effort when creation fails.
     */
    private void cleanupWrittenRefs(List<String> refs) {
        for (String ref : refs) {
            storageService.deleteQuietlyIfExists(ref);
        }
    }
}
