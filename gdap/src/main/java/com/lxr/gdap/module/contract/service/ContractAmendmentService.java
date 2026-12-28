package com.lxr.gdap.module.contract.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.module.contract.dto.AmendmentCreateRequest;
import com.lxr.gdap.module.contract.dto.AmendmentDecisionRequest;
import com.lxr.gdap.module.contract.dto.AmendmentDetailResponse;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractAmendmentMapper;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.ContractVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.sign.dto.SealExecuteRequest;
import com.lxr.gdap.module.sign.dto.SignExecuteResponse;
import com.lxr.gdap.module.sign.entity.SignRecord;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignRecordMapper;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.module.sign.service.PdfStampService;
import com.lxr.gdap.module.sign.service.SignService;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Service managing amendment proposals, enterprise sealing, and employee consent anchoring on ON_CHAIN contracts.
 */
@Service
public class ContractAmendmentService {

    private static final DateTimeFormatter NO_TIME_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.COMPACT_TIME_PATTERN);

    private final LaborContractMapper contractMapper;
    private final ContractSignerMapper signerMapper;
    private final ContractVersionMapper versionMapper;
    private final ContractAmendmentMapper amendmentMapper;
    private final SignTaskMapper signTaskMapper;
    private final SignRecordMapper signRecordMapper;
    private final OrgMemberMapper orgMemberMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SignService signService;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final BlockchainEvidenceService blockchainEvidenceService;
    private final NotificationService notificationService;
    private final CacheSupportService cacheSupportService;

    /**
     * Construct contract amendment service with required mappers and collaborators.
     */
    public ContractAmendmentService(
            LaborContractMapper contractMapper,
            ContractSignerMapper signerMapper,
            ContractVersionMapper versionMapper,
            ContractAmendmentMapper amendmentMapper,
            SignTaskMapper signTaskMapper,
            SignRecordMapper signRecordMapper,
            OrgMemberMapper orgMemberMapper,
            SysOrganizationMapper organizationMapper,
            SignService signService,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            BlockchainEvidenceService blockchainEvidenceService,
            NotificationService notificationService,
            CacheSupportService cacheSupportService
    ) {
        this.contractMapper            = contractMapper;
        this.signerMapper              = signerMapper;
        this.versionMapper             = versionMapper;
        this.amendmentMapper           = amendmentMapper;
        this.signTaskMapper            = signTaskMapper;
        this.signRecordMapper          = signRecordMapper;
        this.orgMemberMapper           = orgMemberMapper;
        this.organizationMapper        = organizationMapper;
        this.signService               = signService;
        this.pdfStampService           = pdfStampService;
        this.storageService            = storageService;
        this.blockchainEvidenceService = blockchainEvidenceService;
        this.notificationService       = notificationService;
        this.cacheSupportService       = cacheSupportService;
    }

    /**
     * Create a proposed amendment against an ON_CHAIN contract, generate its draft PDF, and open a SEAL_STAMP task.
     */
    @Transactional(rollbackFor = Exception.class)
    public AmendmentDetailResponse createAmendment(
            Long contractId,
            AmendmentCreateRequest request,
            LoginUser operator
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long proposerMemberId = OrgContext.getMemberIdOrNull();

        LaborContract contract = requireOrgContract(contractId, orgId);
        if (!ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "Amendments can only be proposed on ON_CHAIN contracts; current status=" + contract.getStatus()
            );
        }

        // Reject concurrent active amendments against the same contract
        Long activeCount = amendmentMapper.selectCount(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getOrgId, orgId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractAmendment::getContractId, contractId)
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
                    "An active amendment proposal already exists for this contract"
            );
        }

        ContractVersion baseVersion = resolveBaseVersion(contract);
        ContractSigner employerSigner = requireSignerByRole(contractId, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYER);
        ContractSigner employeeSigner = findSignerByRole(contractId, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE);

        Long targetUserId = contract.getEmployeeUserId() != null
                ? contract.getEmployeeUserId()
                : (employeeSigner != null ? employeeSigner.getUserId() : null);
        Long targetMemberId = contract.getEmployeeMemberId() != null
                ? contract.getEmployeeMemberId()
                : (employeeSigner != null ? employeeSigner.getOrgMemberId() : null);
        if (targetUserId == null) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "Contract has no bound employee account to confirm the amendment"
            );
        }

        // Insert amendment proposal header in PENDING_SEAL state
        LocalDateTime now = LocalDateTime.now();
        String amendmentNo = CommonConstants.AMENDMENT_NO_PREFIX
                + now.format(NO_TIME_FORMAT)
                + "-"
                + UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase();

        ContractAmendment amendment = new ContractAmendment();
        amendment.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        amendment.setAmendmentType(ContractWorkflowConstants.AMENDMENT_TYPE_AMENDMENT);
        amendment.setOrgId(orgId);
        amendment.setContractId(contractId);
        amendment.setBaseVersionId(baseVersion.getId());
        amendment.setAmendmentNo(amendmentNo);
        amendment.setReason(request.getReason().trim());
        amendment.setDiffSummaryJson(request.getDiffSummaryJson());
        amendment.setProposerMemberId(proposerMemberId);
        amendment.setTargetMemberId(targetMemberId);
        amendment.setTargetUserId(targetUserId);
        amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_SEAL);
        amendment.setCreatedAt(now);
        amendment.setUpdatedAt(now);
        amendmentMapper.insert(amendment);

        // Render and write immutable proposed amendment PDF version
        byte[] amendmentPdf = pdfStampService.generateAmendmentPdf(
                amendmentNo,
                contract.getContractNo(),
                contract.getTitle(),
                baseVersion.getVersionNo(),
                amendment.getReason(),
                request.getDiffSummaryJson(),
                request.getContentSummary()
        );
        ContractVersion latestVersion = requireLatestVersion(contractId);
        int nextVersionNo = latestVersion.getVersionNo() + 1;
        String persistedRef = storageService.writeContractPdfRef(
                contract.getContractNo(),
                nextVersionNo,
                amendmentPdf
        );
        String fileHash = Sha256Utils.sha256Hex(amendmentPdf);

        ContractVersion proposedVersion = new ContractVersion();
        proposedVersion.setContractId(contractId);
        proposedVersion.setVersionNo(nextVersionNo);
        proposedVersion.setVersionType(ContractWorkflowConstants.VERSION_TYPE_AMENDMENT);
        proposedVersion.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_DRAFT);
        proposedVersion.setParentVersionId(baseVersion.getId());
        proposedVersion.setAmendmentId(amendment.getId());
        proposedVersion.setTemplateVersionHash(contract.getTemplateVersionHash());
        proposedVersion.setFileName(storageService.extractFileName(persistedRef));
        proposedVersion.setFilePath(persistedRef);
        proposedVersion.setFileSize((long) amendmentPdf.length);
        proposedVersion.setFileHash(fileHash);
        proposedVersion.setIsFinal(CommonConstants.FLAG_NO);
        proposedVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        proposedVersion.setCreatedBy(operator.getUserId());
        proposedVersion.setCreatedAt(now);
        versionMapper.insert(proposedVersion);

        amendment.setProposedVersionId(proposedVersion.getId());
        amendmentMapper.updateById(amendment);

        // Create SEAL_STAMP task tied to amendmentId while keeping labor_contract ON_CHAIN
        SignTask sealTask = new SignTask();
        sealTask.setTaskNo(generateTaskNo(contractId, amendment.getId()));
        sealTask.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        sealTask.setOrgId(orgId);
        sealTask.setContractId(contractId);
        sealTask.setAmendmentId(amendment.getId());
        sealTask.setSignerId(employerSigner.getId());
        sealTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP);
        sealTask.setSignOrder(1);
        sealTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
        sealTask.setCreatedAt(now);
        sealTask.setUpdatedAt(now);
        signTaskMapper.insert(sealTask);

        notifySealHolders(
                orgId,
                contractId,
                amendment.getId(),
                amendmentNo,
                contract.getContractNo(),
                contract.getTitle(),
                amendment.getReason()
        );
        return AmendmentDetailResponse.builder()
                .amendment(amendment)
                .proposedVersion(proposedVersion)
                .activeTask(sealTask)
                .build();
    }

    /**
     * Apply the enterprise electronic seal onto a PENDING_SEAL amendment by delegating to SignService.
     */
    @Transactional(rollbackFor = Exception.class)
    public AmendmentDetailResponse sealAmendment(
            Long amendmentId,
            SealExecuteRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        Long orgId = OrgContext.requireOrgId();
        ContractAmendment amendment = requireOrgAmendment(amendmentId, orgId);
        if (!ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_SEAL.equals(amendment.getDecision())) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "Amendment is not awaiting enterprise seal: current decision=" + amendment.getDecision()
            );
        }

        SignTask sealTask = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getAmendmentId, amendmentId)
                        .eq(SignTask::getTaskType, ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (sealTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Pending SEAL_STAMP task not found for amendment");
        }

        SignExecuteResponse sealResp = signService.executeSeal(
                sealTask.getId(),
                request != null ? request : new SealExecuteRequest(),
                operator,
                clientIp,
                userAgent
        );

        ContractAmendment refreshed = requireOrgAmendment(amendmentId, orgId);
        ContractVersion proposedVersion = refreshed.getProposedVersionId() != null
                ? versionMapper.selectById(refreshed.getProposedVersionId())
                : null;
        SignTask activeTask = findActiveTask(amendmentId, orgId);

        return AmendmentDetailResponse.builder()
                .amendment(refreshed)
                .proposedVersion(proposedVersion)
                .activeTask(activeTask)
                .anchorResponse(sealResp.getAnchorResponse())
                .build();
    }

    /**
     * Record target employee's ACCEPTED or REJECTED decision on a sealed amendment; ACCEPTED anchors atomically.
     */
    @Transactional(rollbackFor = Exception.class)
    public AmendmentDetailResponse employeeDecision(
            Long amendmentId,
            AmendmentDecisionRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        ContractAmendment amendment = requireOrgAmendment(amendmentId, orgId);

        if (!Objects.equals(operator.getUserId(), amendment.getTargetUserId())) {
            throw new BusinessException(
                    ResultCode.FORBIDDEN,
                    "Only the target employee may accept or reject this amendment proposal"
            );
        }
        if (!ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE.equals(amendment.getDecision())) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "Amendment is not awaiting employee decision: current decision=" + amendment.getDecision()
            );
        }

        String decision = request.getDecision().trim().toUpperCase();
        if (!ContractWorkflowConstants.AMENDMENT_DECISION_ACCEPTED.equals(decision)
                && !ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED.equals(decision)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "decision must be ACCEPTED or REJECTED");
        }

        LaborContract contract = requireOrgContract(amendment.getContractId(), orgId);
        SignTask confirmTask = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getAmendmentId, amendmentId)
                        .eq(SignTask::getTaskType, ContractWorkflowConstants.TASK_TYPE_AMENDMENT_CONFIRM)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (confirmTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Pending AMENDMENT_CONFIRM task not found");
        }

        LocalDateTime now = LocalDateTime.now();
        if (ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED.equals(decision)) {
            return handleAmendmentRejected(
                    contract,
                    amendment,
                    confirmTask,
                    request.getComment(),
                    operator,
                    memberId,
                    clientIp,
                    userAgent,
                    now
            );
        }

        return handleAmendmentAccepted(
                contract,
                amendment,
                confirmTask,
                request,
                operator,
                memberId,
                clientIp,
                userAgent,
                now
        );
    }

    /**
     * List amendments scoped strictly to orgId and limited to targetUserId without contract:view_all/amend.
     */
    public List<ContractAmendment> listAmendments(Long contractId, String decision, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        LambdaQueryWrapper<ContractAmendment> wrapper = new LambdaQueryWrapper<ContractAmendment>()
                .eq(ContractAmendment::getOrgId, orgId)
                .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .orderByDesc(ContractAmendment::getCreatedAt)
                .last(CommonConstants.LIMIT_MAX_LIST_SQL);

        if (!canViewAllAmendments()) {
            wrapper.eq(ContractAmendment::getTargetUserId, currentUserId);
        }
        if (contractId != null) {
            wrapper.eq(ContractAmendment::getContractId, contractId);
        }
        if (StringUtils.hasText(decision)) {
            wrapper.eq(ContractAmendment::getDecision, decision.trim().toUpperCase());
        }

        List<ContractAmendment> list = amendmentMapper.selectList(wrapper);
        return list != null ? list : Collections.emptyList();
    }

    /**
     * Fetch single amendment detail enforcing orgId and participant visibility.
     */
    public AmendmentDetailResponse getAmendmentDetail(Long amendmentId, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        ContractAmendment amendment = requireOrgAmendment(amendmentId, orgId);
        if (!canViewAllAmendments() && !Objects.equals(currentUserId, amendment.getTargetUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Not permitted to view this amendment proposal");
        }

        ContractVersion proposedVersion = amendment.getProposedVersionId() != null
                ? versionMapper.selectById(amendment.getProposedVersionId())
                : null;
        return AmendmentDetailResponse.builder()
                .amendment(amendment)
                .proposedVersion(proposedVersion)
                .activeTask(findActiveTask(amendmentId, orgId))
                .build();
    }

    /**
     * Reject an amendment while leaving the previously anchored effective contract version untouched.
     */
    private AmendmentDetailResponse handleAmendmentRejected(
            LaborContract contract,
            ContractAmendment amendment,
            SignTask confirmTask,
            String comment,
            LoginUser operator,
            Long memberId,
            String clientIp,
            String userAgent,
            LocalDateTime now
    ) {
        confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_REJECTED);
        confirmTask.setCompletedAt(now);
        confirmTask.setUpdatedAt(now);
        signTaskMapper.updateById(confirmTask);

        amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED);
        amendment.setDecisionComment(comment);
        amendment.setDecidedAt(now);
        amendment.setUpdatedAt(now);
        amendmentMapper.updateById(amendment);

        SignRecord record = new SignRecord();
        record.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        record.setOrgId(contract.getOrgId());
        record.setContractId(contract.getId());
        record.setTaskId(confirmTask.getId());
        record.setSignerId(confirmTask.getSignerId());
        record.setOrgMemberId(memberId);
        record.setUserId(operator.getUserId());
        record.setVersionId(amendment.getProposedVersionId());
        record.setSignAction(ContractWorkflowConstants.SIGN_ACTION_REJECT);
        record.setSignType(ContractWorkflowConstants.SIGN_TYPE_AUTO_STAMP);
        record.setStampPage(CommonConstants.PDF_DEFAULT_STAMP_PAGE);
        record.setStampX(0.0);
        record.setStampY(0.0);
        record.setSignComment(comment);
        record.setClientIp(clientIp);
        record.setUserAgent(userAgent);
        record.setSignedAt(now);
        signRecordMapper.insert(record);

        notifyProposer(amendment, contract, "员工已拒绝变更协议");
        return AmendmentDetailResponse.builder()
                .amendment(amendment)
                .proposedVersion(amendment.getProposedVersionId() != null
                        ? versionMapper.selectById(amendment.getProposedVersionId())
                        : null)
                .build();
    }

    /**
     * Accept an amendment: stamp employee signature, write immutable FINAL_SIGNED version, and anchor immediately.
     */
    private AmendmentDetailResponse handleAmendmentAccepted(
            LaborContract contract,
            ContractAmendment amendment,
            SignTask confirmTask,
            AmendmentDecisionRequest request,
            LoginUser operator,
            Long memberId,
            String clientIp,
            String userAgent,
            LocalDateTime now
    ) {
        ContractVersion sealedVersion = versionMapper.selectById(amendment.getProposedVersionId());
        if (sealedVersion == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Sealed amendment PDF version not found");
        }

        byte[] sealedBytes = storageService.readVersionPdf(sealedVersion.getFilePath());
        int stampPage = request.getStampPage() != null ? request.getStampPage() : CommonConstants.PDF_DEFAULT_STAMP_PAGE;
        float stampX = request.getStampX() != null ? request.getStampX().floatValue() : CommonConstants.PDF_DEFAULT_STAMP_X;
        float stampY = request.getStampY() != null ? request.getStampY().floatValue() : 120F;

        byte[] finalPdfBytes = pdfStampService.stampSignature(
                sealedBytes,
                operator.getRealName() != null ? operator.getRealName() : operator.getUsername(),
                ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE,
                2,
                stampPage,
                stampX,
                stampY,
                request.getSignatureImageBase64()
        );

        ContractVersion latestVersion = requireLatestVersion(contract.getId());
        int nextVersionNo = latestVersion.getVersionNo() + 1;
        String writtenRef = null;

        try {
            writtenRef = storageService.writeContractPdfRef(
                    contract.getContractNo(),
                    nextVersionNo,
                    finalPdfBytes
            );
            String finalHash = Sha256Utils.sha256Hex(finalPdfBytes);

            ContractVersion newVersion = new ContractVersion();
            newVersion.setContractId(contract.getId());
            newVersion.setVersionNo(nextVersionNo);
            newVersion.setVersionType(ContractWorkflowConstants.VERSION_TYPE_AMENDMENT);
            newVersion.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED);
            newVersion.setParentVersionId(amendment.getBaseVersionId());
            newVersion.setAmendmentId(amendment.getId());
            newVersion.setTemplateVersionHash(contract.getTemplateVersionHash());
            newVersion.setFileName(storageService.extractFileName(writtenRef));
            newVersion.setFilePath(writtenRef);
            newVersion.setFileSize((long) finalPdfBytes.length);
            newVersion.setFileHash(finalHash);
            newVersion.setIsFinal(CommonConstants.FLAG_YES);
            newVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
            newVersion.setCreatedBy(operator.getUserId());
            newVersion.setCreatedAt(now);
            versionMapper.insert(newVersion);

            // Immediately anchor new amendment version linked to previous evidence ID
            String prevEvidenceId = contract.getLatestEvidenceId() != null ? contract.getLatestEvidenceId() : "";
            EvidenceAnchorResponse anchorResponse = blockchainEvidenceService.anchorContractVersion(
                    contract.getId(),
                    newVersion.getId(),
                    ContractWorkflowConstants.VERSION_TYPE_AMENDMENT,
                    prevEvidenceId,
                    operator.getUserId()
            );

            newVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
            newVersion.setChainEvidenceId(anchorResponse.getEvidenceId());
            versionMapper.updateById(newVersion);

            // Atomically promote new amendment version as the active effective contract version
            contract.setEffectiveVersionId(newVersion.getId());
            contract.setLatestEvidenceId(anchorResponse.getEvidenceId());
            contract.setFinalFileHash(finalHash);
            contract.setCurrentVersionNo(newVersion.getVersionNo());
            contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
            contract.setUpdatedAt(now);
            contractMapper.updateById(contract);

            confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
            confirmTask.setCompletedAt(now);
            confirmTask.setUpdatedAt(now);
            signTaskMapper.updateById(confirmTask);

            amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_ACCEPTED);
            amendment.setDecisionComment(request.getComment());
            amendment.setDecidedAt(now);
            amendment.setProposedVersionId(newVersion.getId());
            amendment.setUpdatedAt(now);
            amendmentMapper.updateById(amendment);

            SignRecord record = new SignRecord();
            record.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
            record.setOrgId(contract.getOrgId());
            record.setContractId(contract.getId());
            record.setTaskId(confirmTask.getId());
            record.setSignerId(confirmTask.getSignerId());
            record.setOrgMemberId(memberId);
            record.setUserId(operator.getUserId());
            record.setVersionId(newVersion.getId());
            record.setSignAction(ContractWorkflowConstants.SIGN_ACTION_SIGN);
            record.setSignType(
                    StringUtils.hasText(request.getSignType())
                            ? request.getSignType()
                            : ContractWorkflowConstants.SIGN_TYPE_AUTO_STAMP
            );
            record.setStampPage(stampPage);
            record.setStampX((double) stampX);
            record.setStampY((double) stampY);
            record.setSignedFileHash(finalHash);
            record.setSignComment(request.getComment());
            record.setClientIp(clientIp);
            record.setUserAgent(userAgent);
            record.setSignedAt(now);
            signRecordMapper.insert(record);

            cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(contract.getOrgId()));
            notifyProposer(amendment, contract, "员工已同意变更并上链");

            return AmendmentDetailResponse.builder()
                    .amendment(amendment)
                    .proposedVersion(newVersion)
                    .anchorResponse(anchorResponse)
                    .build();
        } catch (RuntimeException ex) {
            storageService.deleteQuietlyIfExists(writtenRef);
            throw ex;
        }
    }

    /**
     * Determine whether caller can view all organization amendments.
     */
    private boolean canViewAllAmendments() {
        return OrgContext.isActiveMember()
                && (OrgContext.hasPermission(PermissionConstants.CONTRACT_VIEW_ALL)
                || OrgContext.hasPermission(PermissionConstants.CONTRACT_AMEND));
    }

    /**
     * Load a contract strictly scoped to orgId.
     */
    private LaborContract requireOrgContract(Long contractId, Long orgId) {
        LaborContract contract = contractMapper.selectOne(
                new LambdaQueryWrapper<LaborContract>()
                        .eq(LaborContract::getId, contractId)
                        .eq(LaborContract::getOrgId, orgId)
                        .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
        );
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Labor contract not found: " + contractId);
        }
        return contract;
    }

    /**
     * Load an amendment strictly scoped to orgId.
     */
    private ContractAmendment requireOrgAmendment(Long amendmentId, Long orgId) {
        ContractAmendment amendment = amendmentMapper.selectOne(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getId, amendmentId)
                        .eq(ContractAmendment::getOrgId, orgId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
        );
        if (amendment == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract amendment not found: " + amendmentId);
        }
        return amendment;
    }

    /**
     * Resolve the active base version for an ON_CHAIN contract.
     */
    private ContractVersion resolveBaseVersion(LaborContract contract) {
        if (contract.getEffectiveVersionId() != null) {
            ContractVersion effective = versionMapper.selectById(contract.getEffectiveVersionId());
            if (effective != null) {
                return effective;
            }
        }
        ContractVersion latestFinal = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contract.getId())
                        .eq(ContractVersion::getIsFinal, CommonConstants.FLAG_YES)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (latestFinal == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Base effective contract version not found");
        }
        return latestFinal;
    }

    /**
     * Load the highest version number for a contract.
     */
    private ContractVersion requireLatestVersion(Long contractId) {
        ContractVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract version not found");
        }
        return version;
    }

    /**
     * Load a signer by role or throw NOT_FOUND.
     */
    private ContractSigner requireSignerByRole(Long contractId, String role) {
        ContractSigner signer = findSignerByRole(contractId, role);
        if (signer == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract signer not found for role: " + role);
        }
        return signer;
    }

    /**
     * Find first signer matching role ordered ascending by signOrder.
     */
    private ContractSigner findSignerByRole(Long contractId, String role) {
        return signerMapper.selectOne(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .eq(ContractSigner::getSignerRole, role)
                        .orderByAsc(ContractSigner::getSignOrder)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Find active PENDING task for an amendment proposal.
     */
    private SignTask findActiveTask(Long amendmentId, Long orgId) {
        return signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getAmendmentId, amendmentId)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Notify active members holding seal:company_stamp about a new amendment awaiting seal.
     */
    private void notifySealHolders(
            Long orgId,
            Long contractId,
            Long amendmentId,
            String amendmentNo,
            String contractNo,
            String contractTitle,
            String reason
    ) {
        List<Long> userIds = signTaskMapper.findActiveUserIdsByPermission(
                orgId,
                PermissionConstants.SEAL_COMPANY_STAMP
        );
        if (userIds == null || userIds.isEmpty()) {
            return;
        }

        String orgName = resolveOrgName(orgId);
        String targetPath = "/contracts/detail/" + contractId;
        String contractLabel = StringUtils.hasText(contractTitle)
                ? "《" + contractTitle + "》"
                : "（" + contractNo + "）";
        String reasonPart = StringUtils.hasText(reason) ? "，原因：" + reason : "";
        String content = "合同" + contractLabel + "发起变更协议（" + amendmentNo + reasonPart
                + "），请完成企业盖章后发送员工确认。";
        for (Long userId : userIds) {
            notificationService.sendAsync(
                    userId,
                    orgId,
                    orgName,
                    ContractWorkflowConstants.NOTIFY_BIZ_SEAL_PENDING,
                    amendmentId,
                    targetPath,
                    "变更协议待企业盖章",
                    content
            );
        }
    }

    /**
     * Notify the amendment proposer of employee acceptance or rejection.
     */
    private void notifyProposer(ContractAmendment amendment, LaborContract contract, String title) {
        Long recipientUserId = contract.getInitiatorId();
        if (amendment.getProposerMemberId() != null) {
            OrgMember proposer = orgMemberMapper.selectById(amendment.getProposerMemberId());
            if (proposer != null && proposer.getUserId() != null) {
                recipientUserId = proposer.getUserId();
            }
        }

        String orgName = resolveOrgName(contract.getOrgId());
        String targetPath = "/contracts/detail/" + contract.getId();
        String contractLabel = StringUtils.hasText(contract.getTitle())
                ? "《" + contract.getTitle() + "》"
                : "（" + contract.getContractNo() + "）";
        boolean accepted = ContractWorkflowConstants.AMENDMENT_DECISION_ACCEPTED.equals(amendment.getDecision());
        String content = accepted
                ? "员工已接受合同" + contractLabel + "变更协议（" + amendment.getAmendmentNo() + "），新版本已生效并上链存证。"
                : "员工已拒绝合同" + contractLabel + "变更协议（" + amendment.getAmendmentNo() + "），原合同版本保持有效。";
        notificationService.sendAsync(
                recipientUserId,
                contract.getOrgId(),
                orgName,
                ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
                amendment.getId(),
                targetPath,
                title,
                content
        );
    }

    /**
     * Resolve display name for the owning organization when available.
     */
    private String resolveOrgName(Long orgId) {
        if (orgId == null) {
            return null;
        }
        SysOrganization org = organizationMapper.selectById(orgId);
        if (org == null) {
            return null;
        }
        return org.getOrgName();
    }

    /**
     * Generate a unique task number for an amendment sealing task.
     */
    private String generateTaskNo(Long contractId, Long amendmentId) {
        return CommonConstants.TASK_NO_PREFIX
                + contractId
                + "-A"
                + amendmentId
                + "-"
                + UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase();
    }
}
