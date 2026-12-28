package com.lxr.gdap.module.personal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.PageParamUtils;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.mapper.BlockchainRecordMapper;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.module.contract.dto.ContractTimelineResponse;
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractAmendmentMapper;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.ContractVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.contract.service.DocumentConvertService;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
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
import com.lxr.gdap.module.personal.entity.ContractSignInvite;
import com.lxr.gdap.module.personal.mapper.ContractSignInviteMapper;
import com.lxr.gdap.module.sign.entity.SignRecord;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignRecordMapper;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.module.sign.service.PdfStampService;
import com.lxr.gdap.security.LoginUser;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Service handling org-free personal C2C contract creation, invitation claim, dual signing, and amendment flows.
 */
@Slf4j
@Service
public class PersonalContractService {

    private static final String PERSONAL_SPACE_LABEL = "个人空间";
    private static final String PERSONAL_CONTRACT_PREFIX = "PC-";
    private static final String PERSONAL_AMENDMENT_PREFIX = "PAMD-";
    private static final String PERSONAL_TASK_PREFIX = "PTASK-";
    private static final String PENDING_PARTY_B_LABEL = "待受邀方签署";
    private static final int DEFAULT_EXPIRE_HOURS = 168;
    private static final int MAX_EXPIRE_HOURS = 720;
    private static final int TOKEN_BYTE_LENGTH = 16;
    private static final float ADDENDUM_MARGIN_X = 56F;
    private static final float ADDENDUM_START_Y = 770F;
    private static final float ADDENDUM_LINE_HEIGHT = 17F;
    private static final int ADDENDUM_MAX_UNITS = 76;

    private static final DateTimeFormatter NO_TIME_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.COMPACT_TIME_PATTERN);
    private static final DateTimeFormatter DISPLAY_TIME_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.DATE_TIME_PATTERN);
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.DATE_PATTERN);

    private static final Set<String> VALID_CONTRACT_TYPES = Set.of(
            ContractWorkflowConstants.CONTRACT_TYPE_RENTAL,
            ContractWorkflowConstants.CONTRACT_TYPE_LOAN,
            ContractWorkflowConstants.CONTRACT_TYPE_TRADE,
            ContractWorkflowConstants.CONTRACT_TYPE_SERVICE,
            ContractWorkflowConstants.CONTRACT_TYPE_OTHER
    );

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

    private final SecureRandom secureRandom = new SecureRandom();

    private final LaborContractMapper contractMapper;
    private final ContractSignerMapper signerMapper;
    private final ContractVersionMapper versionMapper;
    private final ContractAmendmentMapper amendmentMapper;
    private final SignTaskMapper signTaskMapper;
    private final SignRecordMapper signRecordMapper;
    private final BlockchainRecordMapper blockchainRecordMapper;
    private final ContractSignInviteMapper inviteMapper;
    private final SysUserMapper userMapper;
    private final DocumentConvertService documentConvertService;
    private final PersonalTemplateService personalTemplateService;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final BlockchainEvidenceService blockchainEvidenceService;
    private final NotificationService notificationService;
    private final GdapProperties properties;
    private final ObjectMapper objectMapper;

    /**
     * Construct personal C2C contract service with required mappers and collaborators.
     */
    public PersonalContractService(
            LaborContractMapper contractMapper,
            ContractSignerMapper signerMapper,
            ContractVersionMapper versionMapper,
            ContractAmendmentMapper amendmentMapper,
            SignTaskMapper signTaskMapper,
            SignRecordMapper signRecordMapper,
            BlockchainRecordMapper blockchainRecordMapper,
            ContractSignInviteMapper inviteMapper,
            SysUserMapper userMapper,
            DocumentConvertService documentConvertService,
            PersonalTemplateService personalTemplateService,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            BlockchainEvidenceService blockchainEvidenceService,
            NotificationService notificationService,
            GdapProperties properties,
            ObjectMapper objectMapper
    ) {
        this.contractMapper            = contractMapper;
        this.signerMapper              = signerMapper;
        this.versionMapper             = versionMapper;
        this.amendmentMapper           = amendmentMapper;
        this.signTaskMapper            = signTaskMapper;
        this.signRecordMapper          = signRecordMapper;
        this.blockchainRecordMapper    = blockchainRecordMapper;
        this.inviteMapper              = inviteMapper;
        this.userMapper                = userMapper;
        this.documentConvertService    = documentConvertService;
        this.personalTemplateService   = personalTemplateService;
        this.pdfStampService           = pdfStampService;
        this.storageService            = storageService;
        this.blockchainEvidenceService = blockchainEvidenceService;
        this.notificationService       = notificationService;
        this.properties                = properties;
        this.objectMapper              = objectMapper;
    }

    /**
     * Paginate personal C2C contracts visible to the authenticated user with filter and keyword support.
     */
    public PageResult<PersonalContractSummaryDTO> listContracts(
            Long currentUserId,
            String filter,
            String contractType,
            String keyword,
            long pageNum,
            long pageSize
    ) {
        LambdaQueryWrapper<LaborContract> wrapper = new LambdaQueryWrapper<LaborContract>()
                .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                .isNull(LaborContract::getOrgId)
                .orderByDesc(LaborContract::getUpdatedAt)
                .orderByDesc(LaborContract::getId);

        // Restrict strictly to contracts initiated by or linked as a signer for the caller
        wrapper.and(w -> w
                .eq(LaborContract::getInitiatorId, currentUserId)
                .or()
                .eq(LaborContract::getEmployeeUserId, currentUserId)
                .or()
                .apply(
                        "EXISTS (SELECT 1 FROM contract_signer cs WHERE cs.contract_id = labor_contract.id AND cs.user_id = {0})",
                        currentUserId
                )
        );

        applyContractListFilter(wrapper, filter, currentUserId);

        if (StringUtils.hasText(contractType)) {
            wrapper.eq(LaborContract::getContractType, contractType.trim().toUpperCase(Locale.ROOT));
        }

        if (StringUtils.hasText(keyword)) {
            String term = keyword.trim();
            wrapper.and(w -> w
                    .like(LaborContract::getTitle, term)
                    .or()
                    .like(LaborContract::getContractNo, term)
            );
        }

        Page<LaborContract> page = contractMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        List<LaborContract> records = page.getRecords() != null ? page.getRecords() : Collections.emptyList();
        if (records.isEmpty()) {
            return PageResult.of(page.getCurrent(), page.getSize(), page.getTotal(), Collections.emptyList());
        }

        // Batch-load signers, invites, pending amendments, and user display names to avoid N+1 queries
        List<PersonalContractSummaryDTO> items = buildSummaryList(records, currentUserId);
        return PageResult.of(page.getCurrent(), page.getSize(), page.getTotal(), items);
    }

    /**
     * Upload a personal contract file, stamp Party A handwritten signature into v2, and issue a one-time invite.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalContractDetailResponse createContract(
            MultipartFile file,
            String title,
            String contractType,
            String signFieldsJson,
            String signatureImageBase64,
            String effectiveDateStr,
            String expireDateStr,
            String bindPhone,
            String expectedNameHint,
            Integer expireHours,
            String remark,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        return createContract(
                file,
                null,
                null,
                null,
                title,
                contractType,
                signFieldsJson,
                signatureImageBase64,
                effectiveDateStr,
                expireDateStr,
                bindPhone,
                expectedNameHint,
                expireHours,
                remark,
                operator,
                clientIp,
                userAgent
        );
    }

    /**
     * Create a personal contract from a reusable template or uploaded file, optionally saving the upload as a template.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalContractDetailResponse createContract(
            MultipartFile file,
            Long templateId,
            Boolean saveAsTemplate,
            String templateName,
            String title,
            String contractType,
            String signFieldsJson,
            String signatureImageBase64,
            String effectiveDateStr,
            String expireDateStr,
            String bindPhone,
            String expectedNameHint,
            Integer expireHours,
            String remark,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        String safeTitle = validateTitle(title);
        String safeType = normalizeContractType(contractType);
        String safeRemark = normalizeOptional(remark, 500);
        String safeBindPhone = normalizeOptional(bindPhone, 32);
        String safeNameHint = normalizeOptional(expectedNameHint, 64);
        int effectiveExpireHours = resolveExpireHours(expireHours);
        LocalDate effectiveDate = parseOptionalDate(effectiveDateStr, "生效日期");
        LocalDate expireDate = parseOptionalDate(expireDateStr, "到期日期");

        if (effectiveDate != null && expireDate != null && expireDate.isBefore(effectiveDate)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "到期日期不能早于生效日期");
        }

        if (!StringUtils.hasText(signatureImageBase64)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请先完成甲方手写签名后再发起合同");
        }

        byte[] signatureBytes = decodeBase64Image(signatureImageBase64);
        if (signatureBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名图片无效");
        }

        // Resolve PDF source from an existing personal template or a newly uploaded document
        DocumentConvertService.NormalizedTemplateFile normalizedUpload = null;
        byte[] sourcePdfBytes;
        int pageCount;
        String effectiveSignFieldsJson;
        Long linkedTemplateId = null;
        Long linkedTemplateVersionId = null;
        String linkedTemplateVersionHash = null;

        if (templateId != null) {
            PersonalTemplateService.PersonalTemplateResolved resolved =
                    personalTemplateService.resolveForContractCreate(templateId, operator.getUserId());
            sourcePdfBytes = resolved.pdfBytes();
            pageCount = resolved.pageCount();
            effectiveSignFieldsJson = StringUtils.hasText(signFieldsJson)
                    ? signFieldsJson
                    : resolved.defaultSignFieldsJson();
            linkedTemplateId = resolved.template().getId();
            linkedTemplateVersionId = resolved.version().getId();
            linkedTemplateVersionHash = resolved.version().getTemplateFileHash();
        } else if (file != null && !file.isEmpty()) {
            normalizedUpload = documentConvertService.normalizeToPdf(file);
            sourcePdfBytes = normalizedUpload.pdfBytes();
            pageCount = normalizedUpload.pageCount();
            effectiveSignFieldsJson = signFieldsJson;
        } else {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请上传合同文件或选择一个已有模板");
        }

        // Validate and normalize required Party A/B signature boxes against the resolved PDF page count
        PersonalTemplateService.ValidatedSignFields validatedFields =
                personalTemplateService.validateAndNormalizePersonalSignFields(effectiveSignFieldsJson, pageCount);
        SignFieldDTO partyAField = validatedFields.partyAField();
        String normalizedSignFieldsJson = validatedFields.normalizedJson();

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime inviteExpireAt = now.plusHours(effectiveExpireHours);
        String contractNo = generateNo(PERSONAL_CONTRACT_PREFIX, now);
        SysUser initiator = userMapper.selectById(operator.getUserId());
        String initiatorName = resolveUserDisplayName(initiator, operator.getRealName(), operator.getUsername());
        String initiatorPhone = initiator != null ? initiator.getPhone() : null;

        List<String> writtenRefs = new ArrayList<>();
        try {
            // Optionally save the uploaded PDF as a reusable personal template without reconverting it
            if (normalizedUpload != null && Boolean.TRUE.equals(saveAsTemplate)) {
                String targetTemplateName;
                if (StringUtils.hasText(templateName)) {
                    targetTemplateName = templateName.trim();
                } else {
                    targetTemplateName = safeTitle.length() > 128 ? safeTitle.substring(0, 128) : safeTitle;
                }

                PersonalTemplateDTO createdTemplate = personalTemplateService.createTemplateFromNormalized(
                        normalizedUpload,
                        targetTemplateName,
                        safeType,
                        normalizedSignFieldsJson,
                        "创建合同同时保存为个人模板",
                        operator.getUserId(),
                        writtenRefs
                );
                linkedTemplateId = createdTemplate.getId();
                linkedTemplateVersionId = createdTemplate.getVersionId();
                linkedTemplateVersionHash = createdTemplate.getTemplateFileHash();
            }

            // Persist original source PDF snapshot as immutable v1 PDF
            String v1Ref = storageService.writeContractPdfRef(
                    contractNo,
                    CommonConstants.INITIAL_VERSION_NO,
                    sourcePdfBytes
            );
            writtenRefs.add(v1Ref);
            String v1Hash = Sha256Utils.sha256Hex(sourcePdfBytes);

            // Persist Party A signature PNG and stamp it directly into the Party A signature box for v2
            String sigFileName = "sig_" + UUID.randomUUID().toString().replace("-", "") + ".png";
            String sigRef = storageService.writePersonalSignatureImageRef(
                    operator.getUserId(),
                    sigFileName,
                    signatureBytes
            );
            writtenRefs.add(sigRef);

            PdfStampService.BoxPlacement placement =
                    pdfStampService.resolveBoxPlacement(sourcePdfBytes, partyAField);
            byte[] v2PdfBytes = pdfStampService.stampSignatureInBox(
                    sourcePdfBytes,
                    partyAField,
                    signatureImageBase64
            );
            String v2Ref = storageService.writeContractPdfRef(contractNo, 2, v2PdfBytes);
            writtenRefs.add(v2Ref);
            String v2Hash = Sha256Utils.sha256Hex(v2PdfBytes);

            // Insert personal contract header with orgId strictly null
            LaborContract contract = new LaborContract();
            contract.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            contract.setOrgId(null);
            contract.setContractNo(contractNo);
            contract.setTitle(safeTitle);
            contract.setTemplateId(linkedTemplateId);
            contract.setTemplateVersionId(linkedTemplateVersionId);
            contract.setTemplateVersionHash(linkedTemplateVersionHash);
            contract.setSignFieldsJson(normalizedSignFieldsJson);
            contract.setBatchId(null);
            contract.setInitiatorMemberId(null);
            contract.setInitiatorId(operator.getUserId());
            contract.setEmployeeMemberId(null);
            contract.setEmployeeUserId(null);
            contract.setContractType(safeType);
            contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED);
            contract.setCurrentVersionNo(2);
            contract.setEffectiveVersionId(null);
            contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            contract.setEffectiveDate(effectiveDate);
            contract.setExpireDate(expireDate);
            contract.setRemark(safeRemark);
            contract.setCreatedAt(now);
            contract.setUpdatedAt(now);
            contract.setDeleted(CommonConstants.DELETED_NO);
            contractMapper.insert(contract);

            // Insert immutable v1 (DRAFT) and v2 (INTERMEDIATE_SIGNED) version records
            ContractVersion v1 = new ContractVersion();
            v1.setContractId(contract.getId());
            v1.setVersionNo(CommonConstants.INITIAL_VERSION_NO);
            v1.setVersionType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL);
            v1.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_DRAFT);
            v1.setFileName(storageService.extractFileName(v1Ref));
            v1.setFilePath(v1Ref);
            v1.setFileSize((long) sourcePdfBytes.length);
            v1.setFileHash(v1Hash);
            v1.setIsFinal(CommonConstants.FLAG_NO);
            v1.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            v1.setCreatedBy(operator.getUserId());
            v1.setCreatedAt(now);
            versionMapper.insert(v1);

            ContractVersion v2 = new ContractVersion();
            v2.setContractId(contract.getId());
            v2.setVersionNo(2);
            v2.setVersionType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL);
            v2.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_INTERMEDIATE_SIGNED);
            v2.setParentVersionId(v1.getId());
            v2.setFileName(storageService.extractFileName(v2Ref));
            v2.setFilePath(v2Ref);
            v2.setFileSize((long) v2PdfBytes.length);
            v2.setFileHash(v2Hash);
            v2.setIsFinal(CommonConstants.FLAG_NO);
            v2.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            v2.setCreatedBy(operator.getUserId());
            v2.setCreatedAt(now);
            versionMapper.insert(v2);

            // Insert Party A (SIGNED) and unassigned Party B (PENDING) signer rows
            ContractSigner partyASigner = new ContractSigner();
            partyASigner.setContractId(contract.getId());
            partyASigner.setOrgMemberId(null);
            partyASigner.setUserId(operator.getUserId());
            partyASigner.setSealId(null);
            partyASigner.setSignerRole(ContractWorkflowConstants.SIGNER_ROLE_PARTY_A);
            partyASigner.setSignerName(initiatorName);
            partyASigner.setSignerPhone(initiatorPhone);
            partyASigner.setSignOrder(1);
            partyASigner.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_SIGNED);
            partyASigner.setSignedAt(now);
            partyASigner.setCreatedAt(now);
            partyASigner.setUpdatedAt(now);
            signerMapper.insert(partyASigner);

            ContractSigner partyBSigner = new ContractSigner();
            partyBSigner.setContractId(contract.getId());
            partyBSigner.setOrgMemberId(null);
            partyBSigner.setUserId(null);
            partyBSigner.setSealId(null);
            partyBSigner.setSignerRole(ContractWorkflowConstants.SIGNER_ROLE_PARTY_B);
            partyBSigner.setSignerName(safeNameHint != null ? safeNameHint : PENDING_PARTY_B_LABEL);
            partyBSigner.setSignerPhone(safeBindPhone);
            partyBSigner.setSignOrder(2);
            partyBSigner.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_PENDING);
            partyBSigner.setSignDeadline(inviteExpireAt);
            partyBSigner.setCreatedAt(now);
            partyBSigner.setUpdatedAt(now);
            signerMapper.insert(partyBSigner);

            // Record Party A completed task and audit record, plus Party B pending task
            SignTask partyATask = new SignTask();
            partyATask.setTaskNo(generateTaskNo(contract.getId(), 1));
            partyATask.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            partyATask.setOrgId(null);
            partyATask.setContractId(contract.getId());
            partyATask.setSignerId(partyASigner.getId());
            partyATask.setTaskType(ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN);
            partyATask.setAssigneeMemberId(null);
            partyATask.setAssigneeUserId(operator.getUserId());
            partyATask.setSignOrder(1);
            partyATask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
            partyATask.setCompletedAt(now);
            partyATask.setCreatedAt(now);
            partyATask.setUpdatedAt(now);
            signTaskMapper.insert(partyATask);

            SignRecord partyARecord = new SignRecord();
            partyARecord.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            partyARecord.setOrgId(null);
            partyARecord.setContractId(contract.getId());
            partyARecord.setTaskId(partyATask.getId());
            partyARecord.setSignerId(partyASigner.getId());
            partyARecord.setOrgMemberId(null);
            partyARecord.setUserId(operator.getUserId());
            partyARecord.setSealId(null);
            partyARecord.setVersionId(v2.getId());
            partyARecord.setSignAction(ContractWorkflowConstants.SIGN_ACTION_SIGN);
            partyARecord.setSignType(ContractWorkflowConstants.SIGN_TYPE_HANDWRITE);
            partyARecord.setSignatureImagePath(sigRef);
            partyARecord.setStampPage(placement.page());
            partyARecord.setStampX((double) placement.x());
            partyARecord.setStampY((double) placement.y());
            partyARecord.setStampWidth((double) placement.width());
            partyARecord.setStampHeight((double) placement.height());
            partyARecord.setSignedFileHash(v2Hash);
            partyARecord.setClientIp(clientIp);
            partyARecord.setUserAgent(userAgent);
            partyARecord.setSignedAt(now);
            signRecordMapper.insert(partyARecord);

            SignTask partyBTask = new SignTask();
            partyBTask.setTaskNo(generateTaskNo(contract.getId(), 2));
            partyBTask.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            partyBTask.setOrgId(null);
            partyBTask.setContractId(contract.getId());
            partyBTask.setSignerId(partyBSigner.getId());
            partyBTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN);
            partyBTask.setAssigneeMemberId(null);
            partyBTask.setAssigneeUserId(null);
            partyBTask.setSignOrder(2);
            partyBTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
            partyBTask.setDueAt(inviteExpireAt);
            partyBTask.setCreatedAt(now);
            partyBTask.setUpdatedAt(now);
            signTaskMapper.insert(partyBTask);

            // Create single-use QR/link invitation bound to Party B signer slot
            ContractSignInvite invite = new ContractSignInvite();
            invite.setContractId(contract.getId());
            invite.setInviteToken(generateSecureToken());
            invite.setInitiatorUserId(operator.getUserId());
            invite.setTargetSignerId(partyBSigner.getId());
            invite.setBindPhone(safeBindPhone);
            invite.setExpectedNameHint(safeNameHint);
            invite.setMaxUses(1);
            invite.setUsedCount(0);
            invite.setExpireAt(inviteExpireAt);
            invite.setStatus(ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE);
            invite.setCreatedAt(now);
            invite.setUpdatedAt(now);
            inviteMapper.insert(invite);

            return getContractDetail(contract.getId(), operator.getUserId());
        } catch (RuntimeException ex) {
            cleanupWrittenRefs(writtenRefs);
            throw ex;
        }
    }

    /**
     * Fetch full detail aggregate for a personal contract accessible to the authenticated participant.
     */
    public PersonalContractDetailResponse getContractDetail(Long contractId, Long currentUserId) {
        LaborContract contract = requirePersonalParticipant(contractId, currentUserId);
        List<ContractSigner> signers = loadSigners(contractId);
        List<ContractVersion> versions = loadVersions(contractId);
        List<SignTask> tasks = loadTasks(contractId);
        List<SignRecord> signRecords = loadSignRecords(contractId);
        List<ContractAmendment> amendments = loadAmendments(contractId);
        BlockchainRecord latestEvidence = blockchainRecordMapper.selectOne(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getContractId, contractId)
                        .orderByDesc(BlockchainRecord::getVersionNo)
                        .orderByDesc(BlockchainRecord::getAnchoredAt)
                        .orderByDesc(BlockchainRecord::getId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );

        String myRole = resolveMyRole(contract, signers, currentUserId);
        boolean isInitiator = Objects.equals(contract.getInitiatorId(), currentUserId);
        ContractSigner partyBSigner = findSignerByRoleOrOrder(
                signers,
                ContractWorkflowConstants.SIGNER_ROLE_PARTY_B,
                2
        );
        boolean canSign = isAwaitingPartyBSign(contract.getStatus())
                && partyBSigner != null
                && Objects.equals(partyBSigner.getUserId(), currentUserId)
                && ContractWorkflowConstants.SIGNER_STATUS_PENDING.equals(partyBSigner.getSignStatus());
        boolean canCancel = isInitiator
                && !ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_REVOKED.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_REJECTED.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_EXPIRED.equals(contract.getStatus());

        ContractAmendment pendingAmendment = findPendingAmendment(amendments);
        boolean isCompleted = ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus());
        boolean canAmend = isCompleted && pendingAmendment == null;
        boolean pendingAmendmentCanDecide = pendingAmendment != null
                && Objects.equals(pendingAmendment.getTargetUserId(), currentUserId);

        PersonalInviteDTO activeInvite = null;
        if (isInitiator) {
            ContractSignInvite invite = findLatestActiveInvite(contractId);
            if (invite != null) {
                activeInvite = toInviteDTO(invite);
            }
        }

        return PersonalContractDetailResponse.builder()
                .contract(contract)
                .signers(signers)
                .versions(versions)
                .tasks(tasks)
                .signRecords(signRecords)
                .amendments(amendments)
                .blockchainRecord(latestEvidence)
                .activeInvite(activeInvite)
                .myRole(myRole)
                .canSign(canSign)
                .canCancel(canCancel)
                .canAmend(canAmend)
                .pendingAmendment(pendingAmendment)
                .pendingAmendmentCanDecide(pendingAmendmentCanDecide)
                .build();
    }

    /**
     * Fetch full version lineage, amendments, signers, tasks, and chain history for a personal contract.
     */
    public ContractTimelineResponse getContractTimeline(Long contractId, Long currentUserId) {
        LaborContract contract = requirePersonalParticipant(contractId, currentUserId);
        List<BlockchainRecord> chainHistory = blockchainEvidenceService.getContractChainHistory(contractId);

        return ContractTimelineResponse.builder()
                .contract(contract)
                .templateSnapshot(null)
                .versions(loadVersions(contractId))
                .amendments(loadAmendments(contractId))
                .chainHistory(chainHistory != null ? chainHistory : Collections.emptyList())
                .signers(loadSigners(contractId))
                .tasks(loadTasks(contractId))
                .build();
    }

    /**
     * Fetch confirmed blockchain evidence history for a personal contract.
     */
    public List<BlockchainRecord> getEvidenceHistory(Long contractId, Long currentUserId) {
        requirePersonalParticipant(contractId, currentUserId);
        List<BlockchainRecord> history = blockchainEvidenceService.getContractChainHistory(contractId);
        return history != null ? history : Collections.emptyList();
    }

    /**
     * Read persisted PDF bytes for a specific version of a personal contract.
     */
    public byte[] downloadVersionPdf(Long contractId, Integer versionNo, Long currentUserId) {
        requirePersonalParticipant(contractId, currentUserId);

        ContractVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .eq(ContractVersion::getVersionNo, versionNo)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "合同版本不存在");
        }

        return storageService.readVersionPdf(version.getFilePath());
    }

    /**
     * Stamp Party B handwritten signature into v3 PDF, lock FINAL_SIGNED, anchor atomically, and notify both parties.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalContractDetailResponse signContract(
            Long contractId,
            PersonalSignRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        LaborContract contract = requirePersonalParticipant(contractId, operator.getUserId());

        if (ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONTRACT_IMMUTABLE, "该个人合同已完成签署或已上链，不可重复签署");
        }

        if (!isAwaitingPartyBSign(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "当前合同状态不允许签署");
        }

        List<ContractSigner> signers = loadSigners(contractId);
        ContractSigner partyBSigner = findSignerByRoleOrOrder(
                signers,
                ContractWorkflowConstants.SIGNER_ROLE_PARTY_B,
                2
        );
        if (partyBSigner == null || !Objects.equals(partyBSigner.getUserId(), operator.getUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅已认领该合同的乙方账号可执行签署");
        }

        if (!ContractWorkflowConstants.SIGNER_STATUS_PENDING.equals(partyBSigner.getSignStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "您已完成签署，无需重复操作");
        }

        SignTask partyBTask = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(SignTask::getAmendmentId)
                        .eq(SignTask::getSignerId, partyBSigner.getId())
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (partyBTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "未找到待签署的乙方任务");
        }

        byte[] signatureBytes = decodeBase64Image(request.getSignatureImageBase64());
        if (signatureBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名图片无效");
        }

        // Load latest intermediate PDF and resolve Party B signature placement box
        ContractVersion latestVersion = requireLatestVersion(contractId);
        byte[] sourcePdfBytes = storageService.readVersionPdf(latestVersion.getFilePath());
        List<SignFieldDTO> fields = parsePersonalSignFields(contract.getSignFieldsJson());
        SignFieldDTO partyBField = personalTemplateService.findPersonalSignField(
                fields,
                ContractWorkflowConstants.SIGN_FIELD_PARTY_B,
                ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN
        );
        if (partyBField == null) {
            throw new BusinessException(ResultCode.CONFLICT, "合同缺少乙方签署区配置");
        }

        List<String> writtenRefs = new ArrayList<>();
        try {
            String sigFileName = "sig_" + UUID.randomUUID().toString().replace("-", "") + ".png";
            String sigRef = storageService.writePersonalSignatureImageRef(
                    operator.getUserId(),
                    sigFileName,
                    signatureBytes
            );
            writtenRefs.add(sigRef);

            PdfStampService.BoxPlacement placement = pdfStampService.resolveBoxPlacement(sourcePdfBytes, partyBField);
            byte[] finalPdfBytes = pdfStampService.stampSignatureInBox(
                    sourcePdfBytes,
                    partyBField,
                    request.getSignatureImageBase64()
            );

            int nextVersionNo = latestVersion.getVersionNo() + 1;
            String v3Ref = storageService.writeContractPdfRef(contract.getContractNo(), nextVersionNo, finalPdfBytes);
            writtenRefs.add(v3Ref);
            String finalHash = Sha256Utils.sha256Hex(finalPdfBytes);

            LocalDateTime now = LocalDateTime.now();
            ContractVersion v3 = new ContractVersion();
            v3.setContractId(contractId);
            v3.setVersionNo(nextVersionNo);
            v3.setVersionType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL);
            v3.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED);
            v3.setParentVersionId(latestVersion.getId());
            v3.setFileName(storageService.extractFileName(v3Ref));
            v3.setFilePath(v3Ref);
            v3.setFileSize((long) finalPdfBytes.length);
            v3.setFileHash(finalHash);
            v3.setIsFinal(CommonConstants.FLAG_YES);
            v3.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            v3.setCreatedBy(operator.getUserId());
            v3.setCreatedAt(now);
            versionMapper.insert(v3);

            partyBSigner.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_SIGNED);
            partyBSigner.setSignedAt(now);
            partyBSigner.setUpdatedAt(now);
            signerMapper.updateById(partyBSigner);

            partyBTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
            partyBTask.setCompletedAt(now);
            partyBTask.setUpdatedAt(now);
            signTaskMapper.updateById(partyBTask);

            SignRecord partyBRecord = new SignRecord();
            partyBRecord.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            partyBRecord.setOrgId(null);
            partyBRecord.setContractId(contractId);
            partyBRecord.setTaskId(partyBTask.getId());
            partyBRecord.setSignerId(partyBSigner.getId());
            partyBRecord.setOrgMemberId(null);
            partyBRecord.setUserId(operator.getUserId());
            partyBRecord.setSealId(null);
            partyBRecord.setVersionId(v3.getId());
            partyBRecord.setSignAction(ContractWorkflowConstants.SIGN_ACTION_SIGN);
            partyBRecord.setSignType(ContractWorkflowConstants.SIGN_TYPE_HANDWRITE);
            partyBRecord.setSignatureImagePath(sigRef);
            partyBRecord.setStampPage(placement.page());
            partyBRecord.setStampX((double) placement.x());
            partyBRecord.setStampY((double) placement.y());
            partyBRecord.setStampWidth((double) placement.width());
            partyBRecord.setStampHeight((double) placement.height());
            partyBRecord.setSignedFileHash(finalHash);
            partyBRecord.setSignComment(normalizeOptional(request.getSignComment(), 500));
            partyBRecord.setClientIp(clientIp);
            partyBRecord.setUserAgent(userAgent);
            partyBRecord.setSignedAt(now);
            signRecordMapper.insert(partyBRecord);

            contract.setCurrentVersionNo(nextVersionNo);
            contract.setEffectiveVersionId(v3.getId());
            contract.setFinalFileHash(finalHash);
            contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_SIGNED);
            contract.setUpdatedAt(now);
            contractMapper.updateById(contract);

            // Atomically anchor finalized v3 PDF on chain inside the same transaction
            blockchainEvidenceService.anchorContractVersion(
                    contractId,
                    v3.getId(),
                    ContractWorkflowConstants.VERSION_TYPE_ORIGINAL,
                    "",
                    operator.getUserId()
            );

            // Notify both initiator and counterparty with personal workspace target route
            String targetPath = "/personal/contracts/" + contractId;
            String content = "个人合同《" + contract.getTitle() + "》（" + contract.getContractNo()
                    + "）已完成双方签署并上链存证。";
            notifyPersonalUser(
                    contract.getInitiatorId(),
                    ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN,
                    contractId,
                    targetPath,
                    "个人合同已签署并上链",
                    content
            );
            notifyPersonalUser(
                    operator.getUserId(),
                    ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN,
                    contractId,
                    targetPath,
                    "个人合同已签署并上链",
                    content
            );

            return getContractDetail(contractId, operator.getUserId());
        } catch (RuntimeException ex) {
            cleanupWrittenRefs(writtenRefs);
            throw ex;
        }
    }

    /**
     * Cancel an unfinalized personal contract (initiator only) and revoke any active invitation link.
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancelContract(Long contractId, Long currentUserId) {
        LaborContract contract = requirePersonalParticipant(contractId, currentUserId);
        if (!Objects.equals(contract.getInitiatorId(), currentUserId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅合同发起方可撤回个人合同");
        }

        if (ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONTRACT_IMMUTABLE, "已签署或已上链的个人合同不可撤回");
        }

        if (ContractWorkflowConstants.CONTRACT_STATUS_REVOKED.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_REJECTED.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_EXPIRED.equals(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "该个人合同已处于终态，无法撤回");
        }

        LocalDateTime now = LocalDateTime.now();

        // Cancel remaining active signing tasks
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
        );
        if (tasks != null) {
            for (SignTask task : tasks) {
                if (ContractWorkflowConstants.TASK_STATUS_PENDING.equals(task.getTaskStatus())
                        || ContractWorkflowConstants.TASK_STATUS_WAITING.equals(task.getTaskStatus())) {
                    task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_CANCELLED);
                    task.setUpdatedAt(now);
                    signTaskMapper.updateById(task);
                }
            }
        }

        // Revoke active invitation links
        revokeActiveInvites(contractId, now);

        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_REVOKED);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);
    }

    /**
     * Revoke existing active invitations and issue a fresh single-use link while counterparty has not claimed.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalInviteDTO regenerateInvite(
            Long contractId,
            PersonalInviteRegenerateRequest request,
            Long currentUserId
    ) {
        LaborContract contract = requirePersonalParticipant(contractId, currentUserId);
        if (!Objects.equals(contract.getInitiatorId(), currentUserId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅合同发起方可重新生成邀请链接");
        }

        if (ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONTRACT_IMMUTABLE, "已签署或已上链的个人合同不可重新邀请");
        }

        if (!isAwaitingPartyBSign(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "当前合同状态不允许重新生成邀请");
        }

        List<ContractSigner> signers = loadSigners(contractId);
        ContractSigner partyBSigner = findSignerByRoleOrOrder(
                signers,
                ContractWorkflowConstants.SIGNER_ROLE_PARTY_B,
                2
        );
        if (partyBSigner == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "未找到乙方签署槽位");
        }

        if (partyBSigner.getUserId() != null) {
            throw new BusinessException(ResultCode.CONFLICT, "乙方已认领该合同，无法重新生成邀请链接");
        }

        PersonalInviteRegenerateRequest safeReq = request != null ? request : new PersonalInviteRegenerateRequest();
        String bindPhone = normalizeOptional(safeReq.getBindPhone(), 32);
        String nameHint = normalizeOptional(safeReq.getExpectedNameHint(), 64);
        int expireHours = resolveExpireHours(safeReq.getExpireHours());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusHours(expireHours);

        // Revoke previous active invites before creating the replacement token
        revokeActiveInvites(contractId, now);

        ContractSignInvite invite = new ContractSignInvite();
        invite.setContractId(contractId);
        invite.setInviteToken(generateSecureToken());
        invite.setInitiatorUserId(currentUserId);
        invite.setTargetSignerId(partyBSigner.getId());
        invite.setBindPhone(bindPhone);
        invite.setExpectedNameHint(nameHint);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setExpireAt(expireAt);
        invite.setStatus(ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE);
        invite.setCreatedAt(now);
        invite.setUpdatedAt(now);
        inviteMapper.insert(invite);

        partyBSigner.setSignerName(nameHint != null ? nameHint : PENDING_PARTY_B_LABEL);
        partyBSigner.setSignerPhone(bindPhone);
        partyBSigner.setSignDeadline(expireAt);
        partyBSigner.setUpdatedAt(now);
        signerMapper.updateById(partyBSigner);

        return toInviteDTO(invite);
    }

    /**
     * Propose a personal amendment or termination directly awaiting counterparty decision (no enterprise seal step).
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalContractDetailResponse proposeAmendment(
            Long contractId,
            PersonalAmendmentRequest request,
            Long currentUserId
    ) {
        LaborContract contract = requirePersonalParticipant(contractId, currentUserId);
        boolean isCompleted = ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus());
        if (!isCompleted) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "仅已签署或已上链的个人合同可发起变更或解除协议"
            );
        }

        String amendmentType = normalizeAmendmentType(request.getAmendmentType());
        Long activeCount = amendmentMapper.selectCount(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getContractId, contractId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .in(
                                ContractAmendment::getDecision,
                                List.of(
                                        ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_SEAL,
                                        ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE
                                )
                        )
        );
        if (activeCount != null && activeCount > 0L) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "当前合同已存在待处理的变更或解除协议"
            );
        }

        List<ContractSigner> signers = loadSigners(contractId);
        ContractSigner targetSigner = resolveCounterpartySigner(contract, signers, currentUserId);
        if (targetSigner == null || targetSigner.getUserId() == null) {
            throw new BusinessException(ResultCode.AMENDMENT_CONFLICT, "未能确定需确认协议的对方账号");
        }

        ContractVersion baseVersion = resolveBaseVersion(contract);
        LocalDateTime now = LocalDateTime.now();
        String amendmentNo = generateNo(PERSONAL_AMENDMENT_PREFIX, now);

        ContractAmendment amendment = new ContractAmendment();
        amendment.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
        amendment.setAmendmentType(amendmentType);
        amendment.setOrgId(null);
        amendment.setContractId(contractId);
        amendment.setBaseVersionId(baseVersion.getId());
        amendment.setProposedVersionId(null);
        amendment.setAmendmentNo(amendmentNo);
        amendment.setReason(request.getReason().trim());
        amendment.setDiffSummaryJson(normalizeOptional(request.getDiffSummaryJson(), 4000));
        amendment.setProposerMemberId(null);
        amendment.setTargetMemberId(null);
        amendment.setTargetUserId(targetSigner.getUserId());
        amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE);
        amendment.setCreatedAt(now);
        amendment.setUpdatedAt(now);
        amendmentMapper.insert(amendment);

        SignTask confirmTask = new SignTask();
        confirmTask.setTaskNo(generateTaskNo(contractId, amendment.getId()));
        confirmTask.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
        confirmTask.setOrgId(null);
        confirmTask.setContractId(contractId);
        confirmTask.setAmendmentId(amendment.getId());
        confirmTask.setSignerId(targetSigner.getId());
        confirmTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_AMENDMENT_CONFIRM);
        confirmTask.setAssigneeMemberId(null);
        confirmTask.setAssigneeUserId(targetSigner.getUserId());
        confirmTask.setSignOrder(2);
        confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
        confirmTask.setCreatedAt(now);
        confirmTask.setUpdatedAt(now);
        signTaskMapper.insert(confirmTask);

        // Notify counterparty in Chinese with personal route
        String typeLabel = ContractWorkflowConstants.AMENDMENT_TYPE_TERMINATION.equals(amendmentType)
                ? "解除协议"
                : "变更协议";
        String targetPath = "/personal/contracts/" + contractId;
        notifyPersonalUser(
                targetSigner.getUserId(),
                ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
                contractId,
                targetPath,
                "收到个人合同" + typeLabel,
                "个人合同《" + contract.getTitle() + "》收到一份待确认的" + typeLabel + "（" + amendmentNo + "），请前往处理。"
        );

        return getContractDetail(contractId, currentUserId);
    }

    /**
     * Accept or reject a personal amendment/termination proposal; acceptance appends a signed addendum and anchors it.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalContractDetailResponse decideAmendment(
            Long amendmentId,
            PersonalAmendmentDecisionRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        ContractAmendment amendment = amendmentMapper.selectById(amendmentId);
        if (amendment == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "变更或解除协议不存在");
        }

        if (!ContractWorkflowConstants.SCOPE_PERSONAL.equals(amendment.getScopeType())
                || amendment.getOrgId() != null) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问非个人空间协议");
        }

        if (!Objects.equals(amendment.getTargetUserId(), operator.getUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅协议对方账号可执行确认操作");
        }

        if (!ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE.equals(amendment.getDecision())) {
            throw new BusinessException(ResultCode.AMENDMENT_CONFLICT, "该协议当前不处于待确认状态");
        }

        String decision = request.getDecision().trim().toUpperCase(Locale.ROOT);
        if (!ContractWorkflowConstants.AMENDMENT_DECISION_ACCEPTED.equals(decision)
                && !ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED.equals(decision)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "decision 仅支持 ACCEPTED 或 REJECTED");
        }

        LaborContract contract = requirePersonalParticipant(amendment.getContractId(), operator.getUserId());
        SignTask confirmTask = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getAmendmentId, amendmentId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .eq(SignTask::getTaskType, ContractWorkflowConstants.TASK_TYPE_AMENDMENT_CONFIRM)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (confirmTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "未找到待处理的协议确认任务");
        }

        List<ContractSigner> signers = loadSigners(contract.getId());
        ContractSigner proposerSigner = resolveCounterpartySigner(contract, signers, operator.getUserId());
        Long proposerUserId = proposerSigner != null ? proposerSigner.getUserId() : null;
        String comment = normalizeOptional(request.getComment(), 500);
        String typeLabel = ContractWorkflowConstants.AMENDMENT_TYPE_TERMINATION.equals(amendment.getAmendmentType())
                ? "解除协议"
                : "变更协议";
        String targetPath = "/personal/contracts/" + contract.getId();
        LocalDateTime now = LocalDateTime.now();

        if (ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED.equals(decision)) {
            confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_REJECTED);
            confirmTask.setCompletedAt(now);
            confirmTask.setUpdatedAt(now);
            signTaskMapper.updateById(confirmTask);

            amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED);
            amendment.setDecisionComment(comment);
            amendment.setDecidedAt(now);
            amendment.setUpdatedAt(now);
            amendmentMapper.updateById(amendment);

            SignRecord rejectRecord = new SignRecord();
            rejectRecord.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            rejectRecord.setOrgId(null);
            rejectRecord.setContractId(contract.getId());
            rejectRecord.setTaskId(confirmTask.getId());
            rejectRecord.setSignerId(confirmTask.getSignerId());
            rejectRecord.setOrgMemberId(null);
            rejectRecord.setUserId(operator.getUserId());
            rejectRecord.setVersionId(amendment.getBaseVersionId());
            rejectRecord.setSignAction(ContractWorkflowConstants.SIGN_ACTION_REJECT);
            rejectRecord.setSignType(ContractWorkflowConstants.SIGN_TYPE_AUTO_STAMP);
            rejectRecord.setStampPage(CommonConstants.PDF_DEFAULT_STAMP_PAGE);
            rejectRecord.setStampX(0.0);
            rejectRecord.setStampY(0.0);
            rejectRecord.setSignComment(comment);
            rejectRecord.setClientIp(clientIp);
            rejectRecord.setUserAgent(userAgent);
            rejectRecord.setSignedAt(now);
            signRecordMapper.insert(rejectRecord);

            notifyPersonalUser(
                    proposerUserId,
                    ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
                    contract.getId(),
                    targetPath,
                    "个人合同" + typeLabel + "被拒绝",
                    "个人合同《" + contract.getTitle() + "》的" + typeLabel + "（" + amendment.getAmendmentNo() + "）已被对方拒绝，原版本继续有效。"
            );

            return getContractDetail(contract.getId(), operator.getUserId());
        }

        // Accepted branch requires handwritten signature and appends a signed addendum/termination page
        if (!StringUtils.hasText(request.getSignatureImageBase64())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "同意协议时必须提供手写签名");
        }

        byte[] signatureBytes = decodeBase64Image(request.getSignatureImageBase64());
        if (signatureBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名图片无效");
        }

        ContractVersion latestVersion = requireLatestVersion(contract.getId());
        byte[] basePdfBytes = storageService.readVersionPdf(latestVersion.getFilePath());
        SysUser confirmer = userMapper.selectById(operator.getUserId());
        String confirmerName = resolveUserDisplayName(confirmer, operator.getRealName(), operator.getUsername());
        String proposerName = proposerSigner != null ? proposerSigner.getSignerName() : "对方";
        String prevEvidenceId = contract.getLatestEvidenceId();

        List<String> writtenRefs = new ArrayList<>();
        try {
            String sigFileName = "sig_amd_" + UUID.randomUUID().toString().replace("-", "") + ".png";
            String sigRef = storageService.writePersonalSignatureImageRef(
                    operator.getUserId(),
                    sigFileName,
                    signatureBytes
            );
            writtenRefs.add(sigRef);

            int baseVersionNo = latestVersion.getVersionNo();
            AppendedPdfResult appended = appendAddendumPageWithSignature(
                    basePdfBytes,
                    contract,
                    amendment,
                    baseVersionNo,
                    proposerName,
                    confirmerName,
                    comment,
                    signatureBytes,
                    now
            );

            int nextVersionNo = baseVersionNo + 1;
            String newPdfRef = storageService.writeContractPdfRef(
                    contract.getContractNo(),
                    nextVersionNo,
                    appended.pdfBytes()
            );
            writtenRefs.add(newPdfRef);
            String newHash = Sha256Utils.sha256Hex(appended.pdfBytes());

            ContractVersion newVersion = new ContractVersion();
            newVersion.setContractId(contract.getId());
            newVersion.setVersionNo(nextVersionNo);
            newVersion.setVersionType(ContractWorkflowConstants.VERSION_TYPE_AMENDMENT);
            newVersion.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED);
            newVersion.setParentVersionId(amendment.getBaseVersionId() != null
                    ? amendment.getBaseVersionId()
                    : latestVersion.getId());
            newVersion.setAmendmentId(amendment.getId());
            newVersion.setFileName(storageService.extractFileName(newPdfRef));
            newVersion.setFilePath(newPdfRef);
            newVersion.setFileSize((long) appended.pdfBytes().length);
            newVersion.setFileHash(newHash);
            newVersion.setIsFinal(CommonConstants.FLAG_YES);
            newVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            newVersion.setCreatedBy(operator.getUserId());
            newVersion.setCreatedAt(now);
            versionMapper.insert(newVersion);

            confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
            confirmTask.setCompletedAt(now);
            confirmTask.setUpdatedAt(now);
            signTaskMapper.updateById(confirmTask);

            amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_ACCEPTED);
            amendment.setProposedVersionId(newVersion.getId());
            amendment.setDecisionComment(comment);
            amendment.setDecidedAt(now);
            amendment.setUpdatedAt(now);
            amendmentMapper.updateById(amendment);

            SignRecord acceptRecord = new SignRecord();
            acceptRecord.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
            acceptRecord.setOrgId(null);
            acceptRecord.setContractId(contract.getId());
            acceptRecord.setTaskId(confirmTask.getId());
            acceptRecord.setSignerId(confirmTask.getSignerId());
            acceptRecord.setOrgMemberId(null);
            acceptRecord.setUserId(operator.getUserId());
            acceptRecord.setVersionId(newVersion.getId());
            acceptRecord.setSignAction(ContractWorkflowConstants.SIGN_ACTION_SIGN);
            acceptRecord.setSignType(ContractWorkflowConstants.SIGN_TYPE_HANDWRITE);
            acceptRecord.setSignatureImagePath(sigRef);
            acceptRecord.setStampPage(appended.pageNo());
            acceptRecord.setStampX((double) appended.sigX());
            acceptRecord.setStampY((double) appended.sigY());
            acceptRecord.setStampWidth((double) appended.sigWidth());
            acceptRecord.setStampHeight((double) appended.sigHeight());
            acceptRecord.setSignedFileHash(newHash);
            acceptRecord.setSignComment(comment);
            acceptRecord.setClientIp(clientIp);
            acceptRecord.setUserAgent(userAgent);
            acceptRecord.setSignedAt(now);
            signRecordMapper.insert(acceptRecord);

            contract.setCurrentVersionNo(nextVersionNo);
            contract.setUpdatedAt(now);
            contractMapper.updateById(contract);

            // Atomically anchor new addendum version chained to previous evidenceId
            blockchainEvidenceService.anchorContractVersion(
                    contract.getId(),
                    newVersion.getId(),
                    ContractWorkflowConstants.VERSION_TYPE_AMENDMENT,
                    prevEvidenceId,
                    operator.getUserId()
            );

            notifyPersonalUser(
                    proposerUserId,
                    ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
                    contract.getId(),
                    targetPath,
                    "个人合同" + typeLabel + "已生效并上链",
                    "个人合同《" + contract.getTitle() + "》的" + typeLabel + "（" + amendment.getAmendmentNo() + "）已获对方同意并完成上链存证。"
            );

            return getContractDetail(contract.getId(), operator.getUserId());
        } catch (RuntimeException ex) {
            cleanupWrittenRefs(writtenRefs);
            throw ex;
        }
    }

    /**
     * Return a masked public preview payload for a personal signing invitation token.
     */
    public PersonalInvitePreviewResponse previewInvite(String token) {
        if (!StringUtils.hasText(token)) {
            return buildInvalidPreview("NOT_FOUND", null);
        }

        ContractSignInvite invite = findInviteByToken(token.trim());
        if (invite == null) {
            return buildInvalidPreview("NOT_FOUND", null);
        }

        LaborContract contract = contractMapper.selectById(invite.getContractId());
        if (contract == null
                || !ContractWorkflowConstants.SCOPE_PERSONAL.equals(contract.getScopeType())
                || contract.getOrgId() != null) {
            return buildInvalidPreview("CONTRACT_UNAVAILABLE", invite.getExpireAt());
        }

        SysUser initiator = userMapper.selectById(invite.getInitiatorUserId());
        String initiatorName = initiator != null
                ? resolveUserDisplayName(initiator, initiator.getRealName(), initiator.getUsername())
                : null;
        String invalidReason = evaluateInviteInvalidReason(invite, contract);

        return PersonalInvitePreviewResponse.builder()
                .contractTitleMasked(maskContractTitle(contract.getTitle()))
                .contractType(contract.getContractType())
                .initiatorNameMasked(maskPersonName(initiatorName))
                .bindPhoneMasked(maskPhone(invite.getBindPhone()))
                .expectedNameHint(invite.getExpectedNameHint())
                .valid(invalidReason == null)
                .invalidReason(invalidReason)
                .expireAt(invite.getExpireAt())
                .contractStatus(contract.getStatus())
                .build();
    }

    /**
     * Atomically claim a single-use personal invitation link and bind the caller as Party B signer.
     */
    @Transactional(rollbackFor = Exception.class)
    public PersonalClaimResponse claimInvite(String token, Long currentUserId) {
        if (!StringUtils.hasText(token)) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "邀请令牌不能为空");
        }

        ContractSignInvite invite = findInviteByToken(token.trim());
        if (invite == null) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "邀请链接不存在");
        }

        LaborContract contract = contractMapper.selectById(invite.getContractId());
        if (contract == null
                || !ContractWorkflowConstants.SCOPE_PERSONAL.equals(contract.getScopeType())
                || contract.getOrgId() != null) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "邀请对应的个人合同不可用");
        }

        if (Objects.equals(invite.getInitiatorUserId(), currentUserId)) {
            throw new BusinessException(ResultCode.CONFLICT, "不能认领自己发起的个人合同");
        }

        if (!isAwaitingPartyBSign(contract.getStatus())) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "该合同当前状态不可认领");
        }

        SysUser claimer = userMapper.selectById(currentUserId);
        if (claimer == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "用户账号不存在");
        }

        if (StringUtils.hasText(invite.getBindPhone())) {
            String expectedPhone = invite.getBindPhone().trim();
            String actualPhone = claimer.getPhone() != null ? claimer.getPhone().trim() : "";
            if (!expectedPhone.equals(actualPhone)) {
                throw new BusinessException(ResultCode.FORBIDDEN, "当前账号手机号与邀请指定手机号不一致");
            }
        }

        // Execute conditional atomic UPDATE so concurrent claims cannot consume the same token twice
        LocalDateTime now = LocalDateTime.now();
        int updated = inviteMapper.claimAtomically(invite.getId(), currentUserId, now);
        if (updated != 1) {
            throw new BusinessException(ResultCode.INVITATION_INVALID, "邀请链接已被使用、已撤回或已过期");
        }

        ContractSigner partyBSigner = invite.getTargetSignerId() != null
                ? signerMapper.selectById(invite.getTargetSignerId())
                : null;
        if (partyBSigner == null) {
            partyBSigner = findSignerByRoleOrOrder(
                    loadSigners(contract.getId()),
                    ContractWorkflowConstants.SIGNER_ROLE_PARTY_B,
                    2
            );
        }
        if (partyBSigner == null) {
            throw new BusinessException(ResultCode.CONFLICT, "合同缺少乙方签署槽位");
        }

        String claimerName = resolveUserDisplayName(claimer, claimer.getRealName(), claimer.getUsername());
        partyBSigner.setUserId(currentUserId);
        partyBSigner.setSignerName(claimerName);
        if (StringUtils.hasText(claimer.getPhone())) {
            partyBSigner.setSignerPhone(claimer.getPhone().trim());
        }
        partyBSigner.setUpdatedAt(now);
        signerMapper.updateById(partyBSigner);

        contract.setEmployeeUserId(currentUserId);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);

        SignTask pendingTask = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contract.getId())
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(SignTask::getAmendmentId)
                        .eq(SignTask::getSignerId, partyBSigner.getId())
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (pendingTask != null) {
            pendingTask.setAssigneeUserId(currentUserId);
            pendingTask.setUpdatedAt(now);
            signTaskMapper.updateById(pendingTask);
        }

        // Notify initiator that counterparty has claimed the contract
        notifyPersonalUser(
                invite.getInitiatorUserId(),
                ContractWorkflowConstants.NOTIFY_BIZ_INVITATION,
                contract.getId(),
                "/personal/contracts/" + contract.getId(),
                "对方已认领个人合同",
                "受邀用户「" + claimerName + "」已认领个人合同《" + contract.getTitle() + "》，正等待对方手写签署。"
        );

        return PersonalClaimResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .status(contract.getStatus())
                .build();
    }

    /**
     * Verify target contract belongs strictly to PERSONAL scope (org_id IS NULL) and caller is a participant.
     */
    private LaborContract requirePersonalParticipant(Long contractId, Long currentUserId) {
        LaborContract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "个人合同不存在");
        }

        if (!ContractWorkflowConstants.SCOPE_PERSONAL.equals(contract.getScopeType())
                || contract.getOrgId() != null) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问非个人空间合同");
        }

        if (Objects.equals(contract.getInitiatorId(), currentUserId)
                || Objects.equals(contract.getEmployeeUserId(), currentUserId)) {
            return contract;
        }

        Long signerMatch = signerMapper.selectCount(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .eq(ContractSigner::getUserId, currentUserId)
        );
        if (signerMatch != null && signerMatch > 0L) {
            return contract;
        }

        throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该个人合同");
    }

    /**
     * Apply list filter tabs (ALL, PENDING_ME, WAITING_OTHER, COMPLETED, CANCELLED) to contract query.
     */
    private void applyContractListFilter(
            LambdaQueryWrapper<LaborContract> wrapper,
            String filter,
            Long currentUserId
    ) {
        if (!StringUtils.hasText(filter)) {
            return;
        }

        String normalized = filter.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(normalized)) {
            return;
        }

        if ("COMPLETED".equals(normalized)) {
            wrapper.in(
                    LaborContract::getStatus,
                    List.of(
                            ContractWorkflowConstants.CONTRACT_STATUS_SIGNED,
                            ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN
                    )
            );
            return;
        }

        if ("CANCELLED".equals(normalized)) {
            wrapper.in(
                    LaborContract::getStatus,
                    List.of(
                            ContractWorkflowConstants.CONTRACT_STATUS_REVOKED,
                            ContractWorkflowConstants.CONTRACT_STATUS_REJECTED,
                            ContractWorkflowConstants.CONTRACT_STATUS_EXPIRED
                    )
            );
            return;
        }

        if ("PENDING_ME".equals(normalized)) {
            wrapper.and(w -> w
                    .and(sign -> sign
                            .in(
                                    LaborContract::getStatus,
                                    List.of(
                                            ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED,
                                            ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN
                                    )
                            )
                            .eq(LaborContract::getEmployeeUserId, currentUserId)
                    )
                    .or()
                    .apply(
                            "EXISTS (SELECT 1 FROM contract_amendment ca WHERE ca.contract_id = labor_contract.id AND ca.scope_type = 'PERSONAL' AND ca.decision = 'PENDING_EMPLOYEE' AND ca.target_user_id = {0})",
                            currentUserId
                    )
            );
            return;
        }

        if ("WAITING_OTHER".equals(normalized)) {
            wrapper.and(w -> w
                    .and(sign -> sign
                            .in(
                                    LaborContract::getStatus,
                                    List.of(
                                            ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED,
                                            ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN
                                    )
                            )
                            .eq(LaborContract::getInitiatorId, currentUserId)
                            .and(other -> other
                                    .isNull(LaborContract::getEmployeeUserId)
                                    .or()
                                    .ne(LaborContract::getEmployeeUserId, currentUserId)
                            )
                    )
                    .or()
                    .apply(
                            "EXISTS (SELECT 1 FROM contract_amendment ca WHERE ca.contract_id = labor_contract.id AND ca.scope_type = 'PERSONAL' AND ca.decision = 'PENDING_EMPLOYEE' AND ca.target_user_id <> {0})",
                            currentUserId
                    )
            );
        }
    }

    /**
     * Build zero-N+1 summary DTO list for a page of personal contracts.
     */
    private List<PersonalContractSummaryDTO> buildSummaryList(
            List<LaborContract> contracts,
            Long currentUserId
    ) {
        Set<Long> contractIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            contractIds.add(contract.getId());
            if (contract.getInitiatorId() != null) {
                userIds.add(contract.getInitiatorId());
            }
            if (contract.getEmployeeUserId() != null) {
                userIds.add(contract.getEmployeeUserId());
            }
        }

        // Batch-load signers grouped by contractId
        List<ContractSigner> allSigners = signerMapper.selectList(
                new LambdaQueryWrapper<ContractSigner>()
                        .in(ContractSigner::getContractId, contractIds)
                        .orderByAsc(ContractSigner::getSignOrder)
        );
        Map<Long, List<ContractSigner>> signersByContract = new HashMap<>();
        if (allSigners != null) {
            for (ContractSigner signer : allSigners) {
                signersByContract.computeIfAbsent(signer.getContractId(), key -> new ArrayList<>()).add(signer);
                if (signer.getUserId() != null) {
                    userIds.add(signer.getUserId());
                }
            }
        }

        // Batch-load latest invitation per contractId
        List<ContractSignInvite> allInvites = inviteMapper.selectList(
                new LambdaQueryWrapper<ContractSignInvite>()
                        .in(ContractSignInvite::getContractId, contractIds)
                        .orderByDesc(ContractSignInvite::getCreatedAt)
                        .orderByDesc(ContractSignInvite::getId)
        );
        Map<Long, ContractSignInvite> latestInviteByContract = new HashMap<>();
        if (allInvites != null) {
            for (ContractSignInvite invite : allInvites) {
                latestInviteByContract.putIfAbsent(invite.getContractId(), invite);
            }
        }

        // Batch-load pending personal amendments per contractId
        List<ContractAmendment> pendingAmendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .in(ContractAmendment::getContractId, contractIds)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .eq(ContractAmendment::getDecision, ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE)
                        .orderByDesc(ContractAmendment::getCreatedAt)
                        .orderByDesc(ContractAmendment::getId)
        );
        Map<Long, ContractAmendment> pendingAmendmentByContract = new HashMap<>();
        if (pendingAmendments != null) {
            for (ContractAmendment amendment : pendingAmendments) {
                pendingAmendmentByContract.putIfAbsent(amendment.getContractId(), amendment);
            }
        }

        // Batch-load user display records
        Map<Long, SysUser> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            List<SysUser> users = userMapper.selectBatchIds(userIds);
            if (users != null) {
                for (SysUser user : users) {
                    userMap.put(user.getId(), user);
                }
            }
        }

        List<PersonalContractSummaryDTO> result = new ArrayList<>(contracts.size());
        for (LaborContract contract : contracts) {
            List<ContractSigner> signers = signersByContract.getOrDefault(contract.getId(), Collections.emptyList());
            ContractSigner partyASigner = findSignerByRoleOrOrder(
                    signers,
                    ContractWorkflowConstants.SIGNER_ROLE_PARTY_A,
                    1
            );
            ContractSigner partyBSigner = findSignerByRoleOrOrder(
                    signers,
                    ContractWorkflowConstants.SIGNER_ROLE_PARTY_B,
                    2
            );
            ContractSignInvite invite = latestInviteByContract.get(contract.getId());
            ContractAmendment pendingAmendment = pendingAmendmentByContract.get(contract.getId());

            SysUser initiator = contract.getInitiatorId() != null ? userMap.get(contract.getInitiatorId()) : null;
            Long counterpartyUserId = contract.getEmployeeUserId() != null
                    ? contract.getEmployeeUserId()
                    : (partyBSigner != null ? partyBSigner.getUserId() : null);
            SysUser counterparty = counterpartyUserId != null ? userMap.get(counterpartyUserId) : null;

            String initiatorName = partyASigner != null && StringUtils.hasText(partyASigner.getSignerName())
                    ? partyASigner.getSignerName()
                    : resolveUserDisplayName(initiator, null, null);
            String counterpartyName = counterparty != null
                    ? resolveUserDisplayName(counterparty, null, null)
                    : (partyBSigner != null ? partyBSigner.getSignerName() : null);
            String rawCounterpartyPhone = counterparty != null && StringUtils.hasText(counterparty.getPhone())
                    ? counterparty.getPhone()
                    : (partyBSigner != null ? partyBSigner.getSignerPhone() : null);

            String myRole = resolveMyRole(contract, signers, currentUserId);
            boolean isInitiator = Objects.equals(contract.getInitiatorId(), currentUserId);
            boolean waitingSignForMe = isAwaitingPartyBSign(contract.getStatus())
                    && Objects.equals(contract.getEmployeeUserId(), currentUserId);
            boolean waitingAmendmentForMe = pendingAmendment != null
                    && Objects.equals(pendingAmendment.getTargetUserId(), currentUserId);
            boolean exposeInviteToken = isInitiator
                    && invite != null
                    && ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE.equals(invite.getStatus());

            result.add(PersonalContractSummaryDTO.builder()
                    .id(contract.getId())
                    .contractNo(contract.getContractNo())
                    .title(contract.getTitle())
                    .contractType(contract.getContractType())
                    .status(contract.getStatus())
                    .chainStatus(contract.getChainStatus())
                    .currentVersionNo(contract.getCurrentVersionNo())
                    .effectiveDate(contract.getEffectiveDate())
                    .expireDate(contract.getExpireDate())
                    .initiatorId(contract.getInitiatorId())
                    .initiatorName(initiatorName)
                    .initiatorAvatarUrl(resolveAvatarUrl(initiator))
                    .counterpartyUserId(counterpartyUserId)
                    .counterpartyName(counterpartyName)
                    .counterpartyAvatarUrl(resolveAvatarUrl(counterparty))
                    .counterpartyPhone(maskPhone(rawCounterpartyPhone))
                    .inviteStatus(invite != null ? invite.getStatus() : null)
                    .inviteToken(exposeInviteToken ? invite.getInviteToken() : null)
                    .inviteExpireAt(invite != null ? invite.getExpireAt() : null)
                    .myRole(myRole)
                    .waitingForMe(waitingSignForMe || waitingAmendmentForMe)
                    .pendingAmendmentId(pendingAmendment != null ? pendingAmendment.getId() : null)
                    .createdAt(contract.getCreatedAt())
                    .updatedAt(contract.getUpdatedAt())
                    .build());
        }

        return result;
    }

    /**
     * Resolve public avatar URL safely when user and avatar object key are present.
     */
    private String resolveAvatarUrl(SysUser user) {
        if (user == null || !StringUtils.hasText(user.getAvatarObjectKey())) {
            return null;
        }
        return storageService.resolvePublicUrl(user.getAvatarObjectKey());
    }

    /**
     * Append a clean A4 addendum or termination page containing the counterparty handwritten signature.
     */
    private AppendedPdfResult appendAddendumPageWithSignature(
            byte[] basePdfBytes,
            LaborContract contract,
            ContractAmendment amendment,
            int baseVersionNo,
            String proposerName,
            String confirmerName,
            String comment,
            byte[] signatureBytes,
            LocalDateTime now
    ) {
        String typeTitle = ContractWorkflowConstants.AMENDMENT_TYPE_TERMINATION.equals(amendment.getAmendmentType())
                ? "个人合同解除终止协议"
                : "个人合同补充变更协议";

        try (PDDocument document = Loader.loadPDF(basePdfBytes);
             FontBundle fonts = loadFontBundle(document);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            int pageNo = document.getNumberOfPages();

            List<String> lines = new ArrayList<>();
            lines.add("协议编号：" + safeString(amendment.getAmendmentNo()));
            lines.add("原合同编号：" + safeString(contract.getContractNo()));
            lines.add("原合同标题：" + safeString(contract.getTitle()));
            lines.add("基准版本：v" + baseVersionNo);
            lines.add("协议类型：" + (ContractWorkflowConstants.AMENDMENT_TYPE_TERMINATION.equals(amendment.getAmendmentType())
                    ? "解除终止"
                    : "条款变更"));
            lines.add("发起方：" + safeString(proposerName));
            lines.add("确认方：" + safeString(confirmerName));
            lines.add("确认时间：" + now.format(DISPLAY_TIME_FORMAT));
            lines.add("----------------------------------------------------------------");
            lines.add("变更/解除原因：");
            lines.addAll(wrapParagraphs(safeString(amendment.getReason())));
            if (StringUtils.hasText(amendment.getDiffSummaryJson())) {
                lines.add("");
                lines.add("条款变更摘要：");
                lines.addAll(wrapParagraphs(amendment.getDiffSummaryJson()));
            }
            if (StringUtils.hasText(comment)) {
                lines.add("");
                lines.add("确认备注：");
                lines.addAll(wrapParagraphs(comment));
            }

            float sigBoxX = ADDENDUM_MARGIN_X;
            float sigBoxY = 110F;
            float sigBoxW = 200F;
            float sigBoxH = 72F;

            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.setNonStrokingColor(new Color(17, 24, 39));
                stream.beginText();
                stream.setFont(fonts.boldFont(), 15F);
                stream.newLineAtOffset(ADDENDUM_MARGIN_X, ADDENDUM_START_Y);
                stream.showText(toRenderableText(typeTitle, fonts.boldFont(), fonts.unicodeCapable()));
                stream.endText();

                float cursorY = ADDENDUM_START_Y - 32F;
                for (String line : lines) {
                    if (cursorY < 210F) {
                        break;
                    }
                    stream.beginText();
                    stream.setFont(fonts.regularFont(), 10.5F);
                    stream.newLineAtOffset(ADDENDUM_MARGIN_X, cursorY);
                    stream.showText(toRenderableText(line, fonts.regularFont(), fonts.unicodeCapable()));
                    stream.endText();
                    cursorY -= ADDENDUM_LINE_HEIGHT;
                }

                // Draw confirmation signature label and embed aspect-fitted handwritten signature
                stream.beginText();
                stream.setFont(fonts.regularFont(), 10F);
                stream.newLineAtOffset(sigBoxX, sigBoxY + sigBoxH + 10F);
                stream.showText(toRenderableText(
                        "确认方手写签名（" + safeString(confirmerName) + "）：",
                        fonts.regularFont(),
                        fonts.unicodeCapable()
                ));
                stream.endText();

                stream.setStrokingColor(new Color(209, 213, 219));
                stream.setLineWidth(0.8F);
                stream.addRect(sigBoxX, sigBoxY, sigBoxW, sigBoxH);
                stream.stroke();

                PDImageXObject image = PDImageXObject.createFromByteArray(document, signatureBytes, "amd_sig");
                float imgW = Math.max(1F, image.getWidth());
                float imgH = Math.max(1F, image.getHeight());
                float scale = Math.min((sigBoxW - 12F) / imgW, (sigBoxH - 12F) / imgH);
                float drawW = imgW * scale;
                float drawH = imgH * scale;
                float drawX = sigBoxX + (sigBoxW - drawW) / 2F;
                float drawY = sigBoxY + (sigBoxH - drawH) / 2F;
                stream.drawImage(image, drawX, drawY, drawW, drawH);
            }

            document.save(outputStream);
            return new AppendedPdfResult(outputStream.toByteArray(), pageNo, sigBoxX, sigBoxY, sigBoxW, sigBoxH);
        } catch (IOException ex) {
            log.error("Failed to append personal amendment page [amendmentNo={}]", amendment.getAmendmentNo(), ex);
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "生成变更/解除协议 PDF 失败", ex);
        }
    }

    /**
     * Load either a configured/system CJK TrueType font or Helvetica ASCII-safe fallback for addendum rendering.
     */
    private FontBundle loadFontBundle(PDDocument document) {
        Path fontPath = resolveCjkFontPath();
        if (fontPath != null) {
            try {
                String lower = fontPath.getFileName().toString().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".ttc")) {
                    TrueTypeCollection collection = new TrueTypeCollection(fontPath.toFile());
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
                    PDFont cjkFont = PDType0Font.load(document, fontPath.toFile());
                    return new FontBundle(cjkFont, cjkFont, true, null);
                }
            } catch (IOException | RuntimeException ex) {
                log.warn("Failed to load CJK font for personal addendum PDF: {}", ex.getMessage());
            }
        }

        PDType1Font boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font regularFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        return new FontBundle(boldFont, regularFont, false, null);
    }

    /**
     * Resolve configured or OS-installed CJK font file path for PDFBox rendering.
     */
    private Path resolveCjkFontPath() {
        String configuredPath = properties != null && properties.getPdf() != null
                ? properties.getPdf().getCjkFontPath()
                : "";
        if (StringUtils.hasText(configuredPath)) {
            String trimmed = configuredPath.trim();
            if (CommonConstants.PDF_FONT_DISABLED_NONE.equalsIgnoreCase(trimmed)
                    || CommonConstants.PDF_FONT_DISABLED_VALUE.equalsIgnoreCase(trimmed)) {
                return null;
            }
            Path customPath = Paths.get(trimmed).toAbsolutePath().normalize();
            if (Files.isRegularFile(customPath)) {
                return customPath;
            }
            return null;
        }

        for (String candidate : SYSTEM_CJK_FONT_CANDIDATES) {
            Path candidatePath = Paths.get(candidate);
            if (Files.isRegularFile(candidatePath)) {
                return candidatePath;
            }
        }
        return null;
    }

    /**
     * Deserialize signFieldsJson into a list of SignFieldDTO objects.
     */
    private List<SignFieldDTO> parsePersonalSignFields(String signFieldsJson) {
        if (!StringUtils.hasText(signFieldsJson)) {
            return Collections.emptyList();
        }
        try {
            List<SignFieldDTO> list = objectMapper.readValue(signFieldsJson, new TypeReference<>() {
            });
            return list != null ? list : Collections.emptyList();
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "签署区 JSON 格式无效", ex);
        }
    }

    /**
     * Evaluate why a personal signing invite cannot currently be used, returning null when valid.
     */
    private String evaluateInviteInvalidReason(ContractSignInvite invite, LaborContract contract) {
        if (!ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE.equals(invite.getStatus())) {
            return invite.getStatus();
        }
        if (invite.getUsedCount() != null
                && invite.getMaxUses() != null
                && invite.getUsedCount() >= invite.getMaxUses()) {
            return ContractWorkflowConstants.PERSONAL_INVITE_CLAIMED;
        }
        if (invite.getExpireAt() != null && !invite.getExpireAt().isAfter(LocalDateTime.now())) {
            return ContractWorkflowConstants.PERSONAL_INVITE_EXPIRED;
        }
        if (!isAwaitingPartyBSign(contract.getStatus())) {
            return "CONTRACT_UNAVAILABLE";
        }
        return null;
    }

    /**
     * Revoke all currently ACTIVE invitations associated with a personal contract.
     */
    private void revokeActiveInvites(Long contractId, LocalDateTime now) {
        List<ContractSignInvite> activeInvites = inviteMapper.selectList(
                new LambdaQueryWrapper<ContractSignInvite>()
                        .eq(ContractSignInvite::getContractId, contractId)
                        .eq(ContractSignInvite::getStatus, ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE)
        );
        if (activeInvites == null || activeInvites.isEmpty()) {
            return;
        }
        for (ContractSignInvite invite : activeInvites) {
            invite.setStatus(ContractWorkflowConstants.PERSONAL_INVITE_REVOKED);
            invite.setUpdatedAt(now);
            inviteMapper.updateById(invite);
        }
    }

    /**
     * Dispatch a personal-space asynchronous notification without failing caller transaction.
     */
    private void notifyPersonalUser(
            Long userId,
            String bizType,
            Long bizId,
            String targetPath,
            String title,
            String content
    ) {
        if (userId == null || notificationService == null) {
            return;
        }
        notificationService.sendAsync(
                userId,
                null,
                PERSONAL_SPACE_LABEL,
                bizType,
                bizId,
                targetPath,
                title,
                content
        );
    }

    /**
     * Load the newest ACTIVE personal signing invite for a contract.
     */
    private ContractSignInvite findLatestActiveInvite(Long contractId) {
        return inviteMapper.selectOne(
                new LambdaQueryWrapper<ContractSignInvite>()
                        .eq(ContractSignInvite::getContractId, contractId)
                        .eq(ContractSignInvite::getStatus, ContractWorkflowConstants.PERSONAL_INVITE_ACTIVE)
                        .orderByDesc(ContractSignInvite::getCreatedAt)
                        .orderByDesc(ContractSignInvite::getId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Look up a personal signing invite record by its unique token string.
     */
    private ContractSignInvite findInviteByToken(String token) {
        return inviteMapper.selectOne(
                new LambdaQueryWrapper<ContractSignInvite>()
                        .eq(ContractSignInvite::getInviteToken, token)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Load signers ordered ascending by signOrder.
     */
    private List<ContractSigner> loadSigners(Long contractId) {
        List<ContractSigner> signers = signerMapper.selectList(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .orderByAsc(ContractSigner::getSignOrder)
        );
        return signers != null ? signers : Collections.emptyList();
    }

    /**
     * Load contract versions ordered ascending by versionNo.
     */
    private List<ContractVersion> loadVersions(Long contractId) {
        List<ContractVersion> versions = versionMapper.selectList(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .orderByAsc(ContractVersion::getVersionNo)
        );
        return versions != null ? versions : Collections.emptyList();
    }

    /**
     * Load personal signing tasks ordered chronologically.
     */
    private List<SignTask> loadTasks(Long contractId) {
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .orderByAsc(SignTask::getCreatedAt)
                        .orderByAsc(SignTask::getSignOrder)
        );
        return tasks != null ? tasks : Collections.emptyList();
    }

    /**
     * Load personal signing records ordered chronologically.
     */
    private List<SignRecord> loadSignRecords(Long contractId) {
        List<SignRecord> records = signRecordMapper.selectList(
                new LambdaQueryWrapper<SignRecord>()
                        .eq(SignRecord::getContractId, contractId)
                        .eq(SignRecord::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .orderByAsc(SignRecord::getSignedAt)
                        .orderByAsc(SignRecord::getId)
        );
        return records != null ? records : Collections.emptyList();
    }

    /**
     * Load personal contract amendments ordered chronologically.
     */
    private List<ContractAmendment> loadAmendments(Long contractId) {
        List<ContractAmendment> amendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getContractId, contractId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .orderByAsc(ContractAmendment::getCreatedAt)
                        .orderByAsc(ContractAmendment::getId)
        );
        return amendments != null ? amendments : Collections.emptyList();
    }

    /**
     * Resolve the active base version for a personal amendment proposal.
     */
    private ContractVersion resolveBaseVersion(LaborContract contract) {
        if (contract.getEffectiveVersionId() != null) {
            ContractVersion effective = versionMapper.selectById(contract.getEffectiveVersionId());
            if (effective != null) {
                return effective;
            }
        }
        return requireLatestVersion(contract.getId());
    }

    /**
     * Load the highest-numbered version row for a contract.
     */
    private ContractVersion requireLatestVersion(Long contractId) {
        ContractVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "合同版本记录不存在");
        }
        return version;
    }

    /**
     * Resolve the caller's role label (PARTY_A or PARTY_B) inside a personal contract.
     */
    private String resolveMyRole(LaborContract contract, List<ContractSigner> signers, Long currentUserId) {
        if (Objects.equals(contract.getInitiatorId(), currentUserId)) {
            return ContractWorkflowConstants.SIGNER_ROLE_PARTY_A;
        }
        for (ContractSigner signer : signers) {
            if (Objects.equals(signer.getUserId(), currentUserId) && StringUtils.hasText(signer.getSignerRole())) {
                return signer.getSignerRole();
            }
        }
        return ContractWorkflowConstants.SIGNER_ROLE_PARTY_B;
    }

    /**
     * Find signer by explicit role name with fallback match on signOrder.
     */
    private ContractSigner findSignerByRoleOrOrder(List<ContractSigner> signers, String role, int order) {
        for (ContractSigner signer : signers) {
            if (role.equals(signer.getSignerRole())) {
                return signer;
            }
        }
        for (ContractSigner signer : signers) {
            if (Objects.equals(signer.getSignOrder(), order)) {
                return signer;
            }
        }
        return null;
    }

    /**
     * Resolve the signer belonging to the other party relative to currentUserId.
     */
    private ContractSigner resolveCounterpartySigner(
            LaborContract contract,
            List<ContractSigner> signers,
            Long currentUserId
    ) {
        if (Objects.equals(contract.getInitiatorId(), currentUserId)) {
            return findSignerByRoleOrOrder(signers, ContractWorkflowConstants.SIGNER_ROLE_PARTY_B, 2);
        }
        return findSignerByRoleOrOrder(signers, ContractWorkflowConstants.SIGNER_ROLE_PARTY_A, 1);
    }

    /**
     * Find an active pending personal amendment awaiting counterparty confirmation.
     */
    private ContractAmendment findPendingAmendment(List<ContractAmendment> amendments) {
        for (int i = amendments.size() - 1; i >= 0; i--) {
            ContractAmendment amendment = amendments.get(i);
            if (ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE.equals(amendment.getDecision())) {
                return amendment;
            }
        }
        return null;
    }

    /**
     * Determine whether contract status indicates it is still awaiting Party B signature.
     */
    private boolean isAwaitingPartyBSign(String status) {
        return ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED.equals(status)
                || ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN.equals(status);
    }

    /**
     * Convert ContractSignInvite entity into initiator-facing DTO.
     */
    private PersonalInviteDTO toInviteDTO(ContractSignInvite invite) {
        return PersonalInviteDTO.builder()
                .id(invite.getId())
                .contractId(invite.getContractId())
                .inviteToken(invite.getInviteToken())
                .bindPhone(invite.getBindPhone())
                .bindPhoneMasked(maskPhone(invite.getBindPhone()))
                .expectedNameHint(invite.getExpectedNameHint())
                .maxUses(invite.getMaxUses())
                .usedCount(invite.getUsedCount())
                .claimedByUserId(invite.getClaimedByUserId())
                .claimedAt(invite.getClaimedAt())
                .expireAt(invite.getExpireAt())
                .status(invite.getStatus())
                .createdAt(invite.getCreatedAt())
                .build();
    }

    /**
     * Build an invalid public invite preview payload without leaking contract metadata.
     */
    private PersonalInvitePreviewResponse buildInvalidPreview(String reason, LocalDateTime expireAt) {
        return PersonalInvitePreviewResponse.builder()
                .valid(false)
                .invalidReason(reason)
                .expireAt(expireAt)
                .build();
    }

    /**
     * Validate and normalize personal contract title.
     */
    private String validateTitle(String title) {
        if (!StringUtils.hasText(title)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "合同标题不能为空");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 200) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "合同标题不能超过200字");
        }
        return trimmed;
    }

    /**
     * Normalize personal contract type defaulting to OTHER.
     */
    private String normalizeContractType(String rawType) {
        if (!StringUtils.hasText(rawType)) {
            return ContractWorkflowConstants.CONTRACT_TYPE_OTHER;
        }
        String normalized = rawType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_CONTRACT_TYPES.contains(normalized)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "不支持的个人合同类型：" + rawType);
        }
        return normalized;
    }

    /**
     * Validate and normalize personal amendment type (AMENDMENT or TERMINATION).
     */
    private String normalizeAmendmentType(String rawType) {
        if (!StringUtils.hasText(rawType)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "协议类型不能为空");
        }
        String normalized = rawType.trim().toUpperCase(Locale.ROOT);
        if (!ContractWorkflowConstants.AMENDMENT_TYPE_AMENDMENT.equals(normalized)
                && !ContractWorkflowConstants.AMENDMENT_TYPE_TERMINATION.equals(normalized)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "协议类型仅支持 AMENDMENT 或 TERMINATION");
        }
        return normalized;
    }

    /**
     * Resolve and validate invitation expiration hours within allowed range.
     */
    private int resolveExpireHours(Integer rawHours) {
        if (rawHours == null) {
            return DEFAULT_EXPIRE_HOURS;
        }
        if (rawHours < 1 || rawHours > MAX_EXPIRE_HOURS) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "邀请有效期必须在 1 到 720 小时之间");
        }
        return rawHours;
    }

    /**
     * Parse an optional yyyy-MM-dd date string into LocalDate.
     */
    private LocalDate parseOptionalDate(String rawDate, String fieldLabel) {
        if (!StringUtils.hasText(rawDate)) {
            return null;
        }
        try {
            return LocalDate.parse(rawDate.trim(), DATE_FORMAT);
        } catch (DateTimeParseException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, fieldLabel + "格式须为 yyyy-MM-dd");
        }
    }

    /**
     * Trim optional text input and enforce maximum character length.
     */
    private String normalizeOptional(String rawValue, int maxLength) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String trimmed = rawValue.trim();
        if (trimmed.length() > maxLength) {
            return trimmed.substring(0, maxLength);
        }
        return trimmed;
    }

    /**
     * Resolve a user's display name preferring realName over username.
     */
    private String resolveUserDisplayName(SysUser user, String fallbackRealName, String fallbackUsername) {
        if (user != null && StringUtils.hasText(user.getRealName())) {
            return user.getRealName().trim();
        }
        if (user != null && StringUtils.hasText(user.getUsername())) {
            return user.getUsername().trim();
        }
        if (StringUtils.hasText(fallbackRealName)) {
            return fallbackRealName.trim();
        }
        if (StringUtils.hasText(fallbackUsername)) {
            return fallbackUsername.trim();
        }
        return "未知用户";
    }

    /**
     * Decode an optional data URI or raw Base64 image string into raw bytes.
     */
    private byte[] decodeBase64Image(String rawBase64) {
        if (!StringUtils.hasText(rawBase64)) {
            return new byte[0];
        }
        String normalized = rawBase64.trim();
        int commaIndex = normalized.indexOf(',');
        if (commaIndex >= 0) {
            normalized = normalized.substring(commaIndex + 1);
        }
        try {
            return Base64.getDecoder().decode(normalized);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "手写签名 Base64 编码格式无效", ex);
        }
    }

    /**
     * Serialize an object into JSON string.
     */
    private String serializeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "序列化签署区配置失败", ex);
        }
    }

    /**
     * Delete freshly written storage objects best-effort when a transaction fails.
     */
    private void cleanupWrittenRefs(List<String> refs) {
        for (String ref : refs) {
            storageService.deleteQuietlyIfExists(ref);
        }
    }

    /**
     * Generate a cryptographically random 32-character lowercase hexadecimal invitation token.
     */
    private String generateSecureToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * Generate a unique prefixed business number using compact timestamp and random suffix.
     */
    private String generateNo(String prefix, LocalDateTime now) {
        String suffix = UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase(Locale.ROOT);
        return prefix + now.format(NO_TIME_FORMAT) + "-" + suffix;
    }

    /**
     * Generate a unique personal signing task number.
     */
    private String generateTaskNo(Long contractId, long seq) {
        String suffix = UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase(Locale.ROOT);
        return PERSONAL_TASK_PREFIX + contractId + "-" + seq + "-" + suffix;
    }

    /**
     * Mask contract title for unauthenticated preview responses.
     */
    private String maskContractTitle(String title) {
        if (!StringUtils.hasText(title)) {
            return null;
        }
        String trimmed = title.trim();
        if (trimmed.length() <= 4) {
            return trimmed.substring(0, 1) + "***";
        }
        return trimmed.substring(0, 4) + "***";
    }

    /**
     * Mask natural-person real name for unauthenticated preview responses.
     */
    private String maskPersonName(String name) {
        if (!StringUtils.hasText(name)) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.length() <= 1) {
            return "*";
        }
        return trimmed.substring(0, 1) + "*".repeat(Math.min(trimmed.length() - 1, 2));
    }

    /**
     * Mask phone number retaining only leading prefix and trailing four digits.
     */
    private String maskPhone(String phone) {
        if (!StringUtils.hasText(phone)) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.length() < 7) {
            return "***";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    /**
     * Split text into wrapped lines respecting wide CJK character widths.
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
                if (units + charWidth > ADDENDUM_MAX_UNITS) {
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
     * Return safe text string compatible with either loaded Unicode font or ASCII fallback font.
     */
    private String toRenderableText(String text, PDFont font, boolean unicodeCapable) {
        String safe = safeString(text).replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        if (unicodeCapable) {
            StringBuilder builder = new StringBuilder(safe.length());
            for (int i = 0; i < safe.length(); i++) {
                String ch = String.valueOf(safe.charAt(i));
                try {
                    font.encode(ch);
                    builder.append(ch);
                } catch (IOException | IllegalArgumentException ex) {
                    builder.append(' ');
                }
            }
            return builder.toString();
        }

        StringBuilder builder = new StringBuilder(safe.length());
        for (int i = 0; i < safe.length(); i++) {
            char ch = safe.charAt(i);
            builder.append(ch >= 32 && ch <= 126 ? ch : '?');
        }
        return builder.toString();
    }

    /**
     * Return empty string for null input text.
     */
    private String safeString(String input) {
        return input == null ? "" : input;
    }

    /**
     * Loaded PDFBox font pair with optional TrueTypeCollection lifecycle management.
     */
    private record FontBundle(
            PDFont boldFont,
            PDFont regularFont,
            boolean unicodeCapable,
            TrueTypeCollection collection
    ) implements AutoCloseable {

        /**
         * Close underlying TrueTypeCollection handle when opened.
         */
        @Override
        public void close() throws IOException {
            if (collection != null) {
                collection.close();
            }
        }
    }

    /**
     * Result container holding the appended addendum PDF bytes and signature box placement metadata.
     */
    private record AppendedPdfResult(
            byte[] pdfBytes,
            int pageNo,
            float sigX,
            float sigY,
            float sigWidth,
            float sigHeight
    ) {
    }
}
