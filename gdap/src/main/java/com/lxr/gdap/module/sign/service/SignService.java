package com.lxr.gdap.module.sign.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.lxr.gdap.module.contract.dto.SignFieldDTO;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractAmendmentMapper;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.ContractVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.contract.mapper.SignBatchMapper;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.entity.OrgSeal;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.mapper.OrgSealMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.sign.dto.SealExecuteRequest;
import com.lxr.gdap.module.sign.dto.SignExecuteRequest;
import com.lxr.gdap.module.sign.dto.SignExecuteResponse;
import com.lxr.gdap.module.sign.entity.SignRecord;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignRecordMapper;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Electronic signing workflow service enforcing enterprise-seal-first stamping and atomic on-chain anchoring.
 */
@Slf4j
@Service
public class SignService {

    private final LaborContractMapper contractMapper;
    private final ContractSignerMapper signerMapper;
    private final ContractVersionMapper versionMapper;
    private final ContractAmendmentMapper amendmentMapper;
    private final SignBatchMapper signBatchMapper;
    private final SignTaskMapper signTaskMapper;
    private final SignRecordMapper signRecordMapper;
    private final OrgSealMapper orgSealMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SignOrderValidator signOrderValidator;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final BlockchainEvidenceService blockchainEvidenceService;
    private final NotificationService notificationService;
    private final CacheSupportService cacheSupportService;
    private final ObjectMapper objectMapper;

    /**
     * Construct signing service with required mappers, validator, stamper, storage, and blockchain service.
     */
    public SignService(
            LaborContractMapper contractMapper,
            ContractSignerMapper signerMapper,
            ContractVersionMapper versionMapper,
            ContractAmendmentMapper amendmentMapper,
            SignBatchMapper signBatchMapper,
            SignTaskMapper signTaskMapper,
            SignRecordMapper signRecordMapper,
            OrgSealMapper orgSealMapper,
            SysOrganizationMapper organizationMapper,
            SignOrderValidator signOrderValidator,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            BlockchainEvidenceService blockchainEvidenceService,
            NotificationService notificationService,
            CacheSupportService cacheSupportService,
            ObjectMapper objectMapper
    ) {
        this.contractMapper            = contractMapper;
        this.signerMapper              = signerMapper;
        this.versionMapper             = versionMapper;
        this.amendmentMapper           = amendmentMapper;
        this.signBatchMapper           = signBatchMapper;
        this.signTaskMapper            = signTaskMapper;
        this.signRecordMapper          = signRecordMapper;
        this.orgSealMapper             = orgSealMapper;
        this.organizationMapper        = organizationMapper;
        this.signOrderValidator        = signOrderValidator;
        this.pdfStampService           = pdfStampService;
        this.storageService            = storageService;
        this.blockchainEvidenceService = blockchainEvidenceService;
        this.notificationService       = notificationService;
        this.cacheSupportService       = cacheSupportService;
        this.objectMapper              = objectMapper;
    }

    /**
     * List org-scoped signing tasks assigned to current user, plus PENDING SEAL_STAMP tasks for seal holders.
     */
    public List<SignTask> listMyTasks(Long userId, String taskStatus) {
        Long orgId = OrgContext.requireOrgId();
        String normalizedStatus = (taskStatus != null && !taskStatus.isBlank())
                ? taskStatus.trim().toUpperCase()
                : null;

        LambdaQueryWrapper<SignTask> myWrapper = new LambdaQueryWrapper<SignTask>()
                .eq(SignTask::getOrgId, orgId)
                .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .eq(SignTask::getAssigneeUserId, userId)
                .orderByDesc(SignTask::getCreatedAt)
                .last(CommonConstants.LIMIT_MAX_LIST_SQL);
        if (normalizedStatus != null) {
            myWrapper.eq(SignTask::getTaskStatus, normalizedStatus);
        }

        Map<Long, SignTask> merged = new LinkedHashMap<>();
        List<SignTask> assigned = signTaskMapper.selectList(myWrapper);
        if (assigned != null) {
            for (SignTask task : assigned) {
                merged.put(task.getId(), task);
            }
        }

        // Include organization PENDING SEAL_STAMP tasks when caller holds seal:company_stamp
        boolean includeSealPool = OrgContext.hasPermission(PermissionConstants.SEAL_COMPANY_STAMP)
                && (normalizedStatus == null || ContractWorkflowConstants.TASK_STATUS_PENDING.equals(normalizedStatus));
        if (includeSealPool) {
            List<SignTask> sealTasks = signTaskMapper.selectList(
                    new LambdaQueryWrapper<SignTask>()
                            .eq(SignTask::getOrgId, orgId)
                            .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                            .eq(SignTask::getTaskType, ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP)
                            .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                            .orderByDesc(SignTask::getCreatedAt)
                            .last(CommonConstants.LIMIT_MAX_LIST_SQL)
            );
            if (sealTasks != null) {
                for (SignTask task : sealTasks) {
                    merged.putIfAbsent(task.getId(), task);
                }
            }
        }

        List<SignTask> result = new ArrayList<>(merged.values());
        result.sort(Comparator.comparing(
                SignTask::getCreatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        return result;
    }

    /**
     * List signing records for a readable contract strictly scoped to the active organization.
     */
    public List<SignRecord> listContractSignRecords(Long contractId, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        LaborContract contract = requireOrgContract(contractId, orgId);
        assertCanReadContract(contract, currentUserId);

        List<SignRecord> records = signRecordMapper.selectList(
                new LambdaQueryWrapper<SignRecord>()
                        .eq(SignRecord::getOrgId, orgId)
                        .eq(SignRecord::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(SignRecord::getContractId, contractId)
                        .orderByAsc(SignRecord::getSignedAt)
        );
        return records != null ? records : Collections.emptyList();
    }

    /**
     * Stamp an organization electronic seal on a PENDING SEAL_STAMP task (original contract or amendment).
     */
    @Transactional(rollbackFor = Exception.class)
    public SignExecuteResponse executeSeal(
            Long taskId,
            SealExecuteRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        SignTask task = requireOrgTask(taskId, orgId);
        LaborContract contract = requireOrgContract(task.getContractId(), orgId);
        ContractSigner signer = signerMapper.selectById(task.getSignerId());
        if (signer == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract signer not found");
        }

        signOrderValidator.validateSealExecution(contract, task, orgId);
        OrgSeal seal = resolveAndValidateOrgSeal(request.getSealId(), signer.getSealId(), orgId);
        SysOrganization org = organizationMapper.selectById(orgId);
        String orgName = org != null ? org.getOrgName() : "Organization #" + orgId;

        if (task.getAmendmentId() != null) {
            return executeAmendmentSeal(contract, task, signer, seal, orgName, request, operator, memberId, clientIp, userAgent);
        }

        // Load latest draft PDF and overlay official enterprise electronic seal (boxed when configured)
        ContractVersion latestVersion = requireLatestVersion(contract.getId());
        byte[] sourcePdfBytes = storageService.readVersionPdf(latestVersion.getFilePath());
        int stampPage = request.getStampPage() != null ? request.getStampPage() : CommonConstants.PDF_DEFAULT_STAMP_PAGE;
        float stampX = request.getStampX() != null ? request.getStampX().floatValue() : 72F;
        float stampY = request.getStampY() != null ? request.getStampY().floatValue() : 120F;
        Double stampWidth = null;
        Double stampHeight = null;
        byte[] sealImageBytes = storageService.readOptionalBytes(seal.getImagePath());

        SignFieldDTO sealField = findSignField(
                contract.getSignFieldsJson(),
                ContractWorkflowConstants.SIGN_FIELD_COMPANY_SEAL
        );
        byte[] sealedPdfBytes;
        if (sealField != null) {
            PdfStampService.BoxPlacement placement = pdfStampService.resolveBoxPlacement(sourcePdfBytes, sealField);
            stampPage = placement.page();
            stampX = placement.x();
            stampY = placement.y();
            stampWidth = (double) placement.width();
            stampHeight = (double) placement.height();
            sealedPdfBytes = pdfStampService.stampCompanySealInBox(
                    sourcePdfBytes,
                    orgName,
                    seal.getSealName(),
                    seal.getSealType(),
                    sealField,
                    sealImageBytes
            );
        } else {
            sealedPdfBytes = pdfStampService.stampCompanySeal(
                    sourcePdfBytes,
                    orgName,
                    seal.getSealName(),
                    seal.getSealType(),
                    stampPage,
                    stampX,
                    stampY,
                    sealImageBytes
            );
        }

        LocalDateTime now = LocalDateTime.now();
        int nextVersionNo = latestVersion.getVersionNo() + 1;
        ContractVersion sealedVersion = persistNewVersion(
                contract,
                nextVersionNo,
                ContractWorkflowConstants.VERSION_TYPE_ORIGINAL,
                ContractWorkflowConstants.VERSION_STAGE_SEALED_PENDING_SIGN,
                latestVersion.getId(),
                null,
                false,
                sealedPdfBytes,
                operator.getUserId(),
                now
        );

        // Complete employer signer & SEAL_STAMP task and record seal audit entry
        signer.setSealId(seal.getId());
        signer.setOrgMemberId(memberId);
        signer.setUserId(operator.getUserId());
        signer.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_SIGNED);
        signer.setSignedAt(now);
        signer.setUpdatedAt(now);
        signerMapper.updateById(signer);

        task.setAssigneeMemberId(memberId);
        task.setAssigneeUserId(operator.getUserId());
        task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
        task.setCompletedAt(now);
        task.setUpdatedAt(now);
        signTaskMapper.updateById(task);

        insertSignRecord(
                orgId,
                contract.getId(),
                task.getId(),
                signer.getId(),
                memberId,
                operator.getUserId(),
                seal.getId(),
                sealedVersion.getId(),
                ContractWorkflowConstants.SIGN_ACTION_SIGN,
                ContractWorkflowConstants.SIGN_TYPE_COMPANY_SEAL,
                seal.getImagePath(),
                stampPage,
                stampX,
                stampY,
                stampWidth,
                stampHeight,
                sealedVersion.getFileHash(),
                request.getComment(),
                clientIp,
                userAgent,
                now
        );

        // Activate order 2 EMPLOYEE_SIGN task and advance contract to PENDING_EMPLOYEE_SIGN
        List<SignTask> contractTasks = loadOriginalTasks(contract.getId(), orgId);
        SignTask nextTask = findNextWaitingTask(contractTasks, task.getSignOrder());
        if (nextTask != null) {
            nextTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
            nextTask.setUpdatedAt(now);
            signTaskMapper.updateById(nextTask);

            if (nextTask.getAssigneeUserId() != null) {
                String targetPath = "/employee/sign/" + contract.getId() + "?taskId=" + nextTask.getId();
                String contractLabel = StringUtils.hasText(contract.getTitle())
                        ? "《" + contract.getTitle() + "》（" + contract.getContractNo() + "）"
                        : "（" + contract.getContractNo() + "）";
                String orgLabel = StringUtils.hasText(orgName) ? "「" + orgName + "」" : "所属组织";
                notificationService.sendAsync(
                        nextTask.getAssigneeUserId(),
                        orgId,
                        orgName,
                        ContractWorkflowConstants.NOTIFY_BIZ_SIGN_TASK,
                        contract.getId(),
                        targetPath,
                        "合同待您手写签署",
                        orgLabel + "已完成合同" + contractLabel + "企业盖章，请阅读条款并完成手写签署。"
                );
            }
        }

        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN);
        contract.setCurrentVersionNo(sealedVersion.getVersionNo());
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);
        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));

        return SignExecuteResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .contractStatus(contract.getStatus())
                .taskId(task.getId())
                .taskType(task.getTaskType())
                .versionNo(sealedVersion.getVersionNo())
                .versionStage(sealedVersion.getVersionStage())
                .finalVersion(false)
                .signedFileHash(sealedVersion.getFileHash())
                .build();
    }

    /**
     * Execute an EMPLOYEE_SIGN task; atomically anchors the final version on chain or rolls back completely.
     */
    @Transactional(rollbackFor = Exception.class)
    public SignExecuteResponse executeSign(
            Long taskId,
            SignExecuteRequest request,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        SignTask task = requireOrgTask(taskId, orgId);
        LaborContract contract = requireOrgContract(task.getContractId(), orgId);
        ContractSigner signer = signerMapper.selectById(task.getSignerId());
        if (signer == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract signer not found");
        }

        List<SignTask> allTasks = loadOriginalTasks(contract.getId(), orgId);
        signOrderValidator.validateSignExecution(contract, task, allTasks, operator.getUserId());

        // Read latest sealed/intermediate PDF and stamp inside locked template sign box when configured
        ContractVersion latestVersion = requireLatestVersion(contract.getId());
        byte[] sourcePdfBytes = storageService.readVersionPdf(latestVersion.getFilePath());

        int stampPage = request.getStampPage() != null ? request.getStampPage() : CommonConstants.PDF_DEFAULT_STAMP_PAGE;
        float stampX = request.getStampX() != null ? request.getStampX().floatValue() : CommonConstants.PDF_DEFAULT_STAMP_X;
        float stampY = request.getStampY() != null ? request.getStampY().floatValue() : 0F;
        Double stampWidth = null;
        Double stampHeight = null;

        SignFieldDTO employeeSignField = findSignField(
                contract.getSignFieldsJson(),
                ContractWorkflowConstants.SIGN_FIELD_EMPLOYEE_SIGN
        );
        byte[] stampedPdfBytes;
        if (employeeSignField != null) {
            if (!StringUtils.hasText(request.getSignatureImageBase64())) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "请先手写签署您的姓名后再提交");
            }
            PdfStampService.BoxPlacement placement =
                    pdfStampService.resolveBoxPlacement(sourcePdfBytes, employeeSignField);
            stampPage = placement.page();
            stampX = placement.x();
            stampY = placement.y();
            stampWidth = (double) placement.width();
            stampHeight = (double) placement.height();
            stampedPdfBytes = pdfStampService.stampSignatureInBox(
                    sourcePdfBytes,
                    employeeSignField,
                    request.getSignatureImageBase64()
            );
        } else {
            stampedPdfBytes = pdfStampService.stampSignature(
                    sourcePdfBytes,
                    signer.getSignerName(),
                    signer.getSignerRole(),
                    signer.getSignOrder(),
                    stampPage,
                    stampX,
                    stampY,
                    request.getSignatureImageBase64()
            );
        }

        SignTask nextTask = findNextWaitingTask(allTasks, task.getSignOrder());
        boolean finalSigner = (nextTask == null);
        int nextVersionNo = latestVersion.getVersionNo() + 1;
        String versionStage = finalSigner
                ? ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED
                : ContractWorkflowConstants.VERSION_STAGE_INTERMEDIATE_SIGNED;

        // Write immutable PDF via active storage gateway (S3 or local), then anchor atomically if final
        String writtenRef = null;
        String signatureRef = persistSignatureImageQuietly(orgId, request.getSignatureImageBase64());
        try {
            writtenRef = storageService.writeContractPdfRef(
                    contract.getContractNo(),
                    nextVersionNo,
                    stampedPdfBytes
            );
            String signedFileHash = Sha256Utils.sha256Hex(stampedPdfBytes);

            LocalDateTime now = LocalDateTime.now();
            ContractVersion newVersion = insertVersionRow(
                    contract,
                    nextVersionNo,
                    ContractWorkflowConstants.VERSION_TYPE_ORIGINAL,
                    versionStage,
                    latestVersion.getId(),
                    null,
                    finalSigner,
                    writtenRef,
                    stampedPdfBytes.length,
                    signedFileHash,
                    operator.getUserId(),
                    now
            );

            signer.setOrgMemberId(memberId != null ? memberId : signer.getOrgMemberId());
            signer.setUserId(operator.getUserId());
            signer.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_SIGNED);
            signer.setSignedAt(now);
            signer.setUpdatedAt(now);
            signerMapper.updateById(signer);

            task.setAssigneeMemberId(memberId != null ? memberId : task.getAssigneeMemberId());
            task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
            task.setCompletedAt(now);
            task.setUpdatedAt(now);
            signTaskMapper.updateById(task);

            insertSignRecord(
                    orgId,
                    contract.getId(),
                    task.getId(),
                    signer.getId(),
                    memberId,
                    operator.getUserId(),
                    null,
                    newVersion.getId(),
                    ContractWorkflowConstants.SIGN_ACTION_SIGN,
                    request.getSignType() != null ? request.getSignType() : ContractWorkflowConstants.SIGN_TYPE_AUTO_STAMP,
                    signatureRef,
                    stampPage,
                    stampX,
                    stampY,
                    stampWidth,
                    stampHeight,
                    signedFileHash,
                    request.getSignComment(),
                    clientIp,
                    userAgent,
                    now
            );

            contract.setCurrentVersionNo(newVersion.getVersionNo());
            contract.setUpdatedAt(now);

            EvidenceAnchorResponse anchorResponse = null;
            if (nextTask != null) {
                nextTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
                nextTask.setUpdatedAt(now);
                signTaskMapper.updateById(nextTask);

                contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED);
                contractMapper.updateById(contract);

                if (nextTask.getAssigneeUserId() != null) {
                    SysOrganization org = organizationMapper.selectById(orgId);
                    String orgName = org != null ? org.getOrgName() : null;
                    String targetPath = "/employee/sign/" + contract.getId() + "?taskId=" + nextTask.getId();
                    String contractLabel = StringUtils.hasText(contract.getTitle())
                            ? "《" + contract.getTitle() + "》（" + contract.getContractNo() + "）"
                            : "（" + contract.getContractNo() + "）";
                    notificationService.sendAsync(
                            nextTask.getAssigneeUserId(),
                            orgId,
                            orgName,
                            ContractWorkflowConstants.NOTIFY_BIZ_SIGN_TASK,
                            contract.getId(),
                            targetPath,
                            "轮到您签署合同",
                            "合同" + contractLabel + "前序签署已完成，现轮到第 " + nextTask.getSignOrder() + " 顺位签署，请尽快处理。"
                    );
                }
            } else {
                // Atomic anchoring on final signature: any failure rolls back entire signing transaction
                anchorResponse = blockchainEvidenceService.anchorContractVersion(
                        contract.getId(),
                        newVersion.getId(),
                        ContractWorkflowConstants.VERSION_TYPE_ORIGINAL,
                        "",
                        operator.getUserId()
                );

                newVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
                newVersion.setChainEvidenceId(anchorResponse.getEvidenceId());
                versionMapper.updateById(newVersion);

                contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN);
                contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
                contract.setEffectiveVersionId(newVersion.getId());
                contract.setLatestEvidenceId(anchorResponse.getEvidenceId());
                contract.setFinalFileHash(signedFileHash);
                contractMapper.updateById(contract);

                if (contract.getBatchId() != null) {
                    signBatchMapper.incrementCompletedCount(contract.getBatchId(), orgId);
                }
            }

            cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
            return SignExecuteResponse.builder()
                    .contractId(contract.getId())
                    .contractNo(contract.getContractNo())
                    .contractStatus(contract.getStatus())
                    .taskId(task.getId())
                    .taskType(task.getTaskType())
                    .versionNo(newVersion.getVersionNo())
                    .versionStage(newVersion.getVersionStage())
                    .finalVersion(finalSigner)
                    .signedFileHash(signedFileHash)
                    .anchorResponse(anchorResponse)
                    .build();
        } catch (RuntimeException ex) {
            storageService.deleteQuietlyIfExists(writtenRef);
            storageService.deleteQuietlyIfExists(signatureRef);
            throw ex;
        }
    }

    /**
     * Reject an active signing or sealing task and cancel remaining waiting tasks without anchoring.
     */
    @Transactional(rollbackFor = Exception.class)
    public void rejectSign(
            Long taskId,
            String reason,
            LoginUser operator,
            String clientIp,
            String userAgent
    ) {
        Long orgId = OrgContext.requireOrgId();
        Long memberId = OrgContext.getMemberIdOrNull();
        SignTask task = requireOrgTask(taskId, orgId);
        LaborContract contract = requireOrgContract(task.getContractId(), orgId);
        boolean isAmendmentTask = task.getAmendmentId() != null;

        List<SignTask> siblingTasks = isAmendmentTask
                ? loadAmendmentTasks(task.getAmendmentId(), orgId)
                : loadOriginalTasks(contract.getId(), orgId);
        boolean hasSealPerm = OrgContext.hasPermission(PermissionConstants.SEAL_COMPANY_STAMP);
        signOrderValidator.validateRejectExecution(contract, task, siblingTasks, operator.getUserId(), hasSealPerm);

        LocalDateTime now = LocalDateTime.now();
        task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_REJECTED);
        task.setCompletedAt(now);
        task.setUpdatedAt(now);
        signTaskMapper.updateById(task);

        for (SignTask other : siblingTasks) {
            if (ContractWorkflowConstants.TASK_STATUS_WAITING.equals(other.getTaskStatus())) {
                other.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_CANCELLED);
                other.setUpdatedAt(now);
                signTaskMapper.updateById(other);
            }
        }

        insertSignRecord(
                orgId,
                contract.getId(),
                task.getId(),
                task.getSignerId(),
                memberId,
                operator.getUserId(),
                null,
                null,
                ContractWorkflowConstants.SIGN_ACTION_REJECT,
                ContractWorkflowConstants.SIGN_TYPE_AUTO_STAMP,
                null,
                CommonConstants.PDF_DEFAULT_STAMP_PAGE,
                0F,
                0F,
                null,
                reason,
                clientIp,
                userAgent,
                now
        );

        if (isAmendmentTask) {
            ContractAmendment amendment = amendmentMapper.selectOne(
                    new LambdaQueryWrapper<ContractAmendment>()
                            .eq(ContractAmendment::getId, task.getAmendmentId())
                            .eq(ContractAmendment::getOrgId, orgId)
            );
            if (amendment != null) {
                amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_REJECTED);
                amendment.setDecisionComment(reason);
                amendment.setDecidedAt(now);
                amendment.setUpdatedAt(now);
                amendmentMapper.updateById(amendment);
            }
        } else {
            ContractSigner signer = signerMapper.selectById(task.getSignerId());
            if (signer != null) {
                signer.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_REJECTED);
                signer.setUpdatedAt(now);
                signerMapper.updateById(signer);
            }
            contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_REJECTED);
            contract.setUpdatedAt(now);
            contractMapper.updateById(contract);
        }

        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
    }

    /**
     * Execute enterprise sealing on an amendment proposal and activate target employee confirmation task.
     */
    private SignExecuteResponse executeAmendmentSeal(
            LaborContract contract,
            SignTask task,
            ContractSigner employerSigner,
            OrgSeal seal,
            String orgName,
            SealExecuteRequest request,
            LoginUser operator,
            Long memberId,
            String clientIp,
            String userAgent
    ) {
        Long orgId = contract.getOrgId();
        ContractAmendment amendment = amendmentMapper.selectOne(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getId, task.getAmendmentId())
                        .eq(ContractAmendment::getOrgId, orgId)
        );
        if (amendment == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract amendment not found");
        }
        if (!ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_SEAL.equals(amendment.getDecision())) {
            throw new BusinessException(
                    ResultCode.AMENDMENT_CONFLICT,
                    "Amendment is not awaiting enterprise seal: current decision=" + amendment.getDecision()
            );
        }

        ContractVersion proposedVersion = versionMapper.selectById(amendment.getProposedVersionId());
        if (proposedVersion == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Amendment proposed PDF version not found");
        }

        byte[] sourcePdfBytes = storageService.readVersionPdf(proposedVersion.getFilePath());
        int stampPage = request.getStampPage() != null ? request.getStampPage() : CommonConstants.PDF_DEFAULT_STAMP_PAGE;
        float stampX = request.getStampX() != null ? request.getStampX().floatValue() : 72F;
        float stampY = request.getStampY() != null ? request.getStampY().floatValue() : 120F;
        byte[] sealImageBytes = storageService.readOptionalBytes(seal.getImagePath());

        byte[] sealedPdfBytes = pdfStampService.stampCompanySeal(
                sourcePdfBytes,
                orgName,
                seal.getSealName(),
                seal.getSealType(),
                stampPage,
                stampX,
                stampY,
                sealImageBytes
        );

        ContractVersion latestVersion = requireLatestVersion(contract.getId());
        LocalDateTime now = LocalDateTime.now();
        ContractVersion sealedVersion = persistNewVersion(
                contract,
                latestVersion.getVersionNo() + 1,
                ContractWorkflowConstants.VERSION_TYPE_AMENDMENT,
                ContractWorkflowConstants.VERSION_STAGE_SEALED_PENDING_SIGN,
                proposedVersion.getId(),
                amendment.getId(),
                false,
                sealedPdfBytes,
                operator.getUserId(),
                now
        );

        // Complete SEAL_STAMP task and record seal action
        task.setAssigneeMemberId(memberId);
        task.setAssigneeUserId(operator.getUserId());
        task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
        task.setCompletedAt(now);
        task.setUpdatedAt(now);
        signTaskMapper.updateById(task);

        insertSignRecord(
                orgId,
                contract.getId(),
                task.getId(),
                employerSigner.getId(),
                memberId,
                operator.getUserId(),
                seal.getId(),
                sealedVersion.getId(),
                ContractWorkflowConstants.SIGN_ACTION_SIGN,
                ContractWorkflowConstants.SIGN_TYPE_COMPANY_SEAL,
                seal.getImagePath(),
                stampPage,
                stampX,
                stampY,
                sealedVersion.getFileHash(),
                request.getComment(),
                clientIp,
                userAgent,
                now
        );

        // Advance amendment to PENDING_EMPLOYEE and create AMENDMENT_CONFIRM task for target employee
        ContractSigner employeeSigner = signerMapper.selectOne(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contract.getId())
                        .eq(ContractSigner::getSignerRole, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE)
                        .orderByAsc(ContractSigner::getSignOrder)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        Long confirmSignerId = employeeSigner != null ? employeeSigner.getId() : employerSigner.getId();

        SignTask confirmTask = new SignTask();
        confirmTask.setTaskNo(generateTaskNo(contract.getId(), amendment.getId()));
        confirmTask.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        confirmTask.setOrgId(orgId);
        confirmTask.setContractId(contract.getId());
        confirmTask.setAmendmentId(amendment.getId());
        confirmTask.setSignerId(confirmSignerId);
        confirmTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_AMENDMENT_CONFIRM);
        confirmTask.setAssigneeMemberId(amendment.getTargetMemberId());
        confirmTask.setAssigneeUserId(amendment.getTargetUserId());
        confirmTask.setSignOrder(2);
        confirmTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
        confirmTask.setCreatedAt(now);
        confirmTask.setUpdatedAt(now);
        signTaskMapper.insert(confirmTask);

        amendment.setProposedVersionId(sealedVersion.getId());
        amendment.setDecision(ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE);
        amendment.setUpdatedAt(now);
        amendmentMapper.updateById(amendment);

        if (amendment.getTargetUserId() != null) {
            String targetPath = "/employee/sign/" + contract.getId() + "?taskId=" + confirmTask.getId();
            String contractLabel = StringUtils.hasText(contract.getTitle())
                    ? "《" + contract.getTitle() + "》"
                    : "（" + contract.getContractNo() + "）";
            String orgLabel = StringUtils.hasText(orgName) ? "「" + orgName + "」" : "所属组织";
            notificationService.sendAsync(
                    amendment.getTargetUserId(),
                    orgId,
                    orgName,
                    ContractWorkflowConstants.NOTIFY_BIZ_AMENDMENT,
                    amendment.getId(),
                    targetPath,
                    "变更协议待您确认",
                    orgLabel + "已盖章提交合同" + contractLabel + "变更协议（" + amendment.getAmendmentNo() + "），请查阅修改内容后选择同意或拒绝。"
            );
        }

        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
        return SignExecuteResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .contractStatus(contract.getStatus())
                .amendmentId(amendment.getId())
                .taskId(task.getId())
                .taskType(task.getTaskType())
                .versionNo(sealedVersion.getVersionNo())
                .versionStage(sealedVersion.getVersionStage())
                .finalVersion(false)
                .signedFileHash(sealedVersion.getFileHash())
                .build();
    }

    /**
     * Resolve and validate an enabled seal strictly belonging to the active organization.
     */
    private OrgSeal resolveAndValidateOrgSeal(Long requestedSealId, Long fallbackSealId, Long orgId) {
        Long effectiveSealId = requestedSealId != null ? requestedSealId : fallbackSealId;
        if (effectiveSealId != null) {
            OrgSeal seal = orgSealMapper.selectOne(
                    new LambdaQueryWrapper<OrgSeal>()
                            .eq(OrgSeal::getId, effectiveSealId)
                            .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                            .eq(OrgSeal::getOrgId, orgId)
            );
            if (seal == null || !Objects.equals(CommonConstants.STATUS_ENABLED, seal.getStatus())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "Active organization seal not found: " + effectiveSealId);
            }
            return seal;
        }

        OrgSeal defaultSeal = orgSealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(OrgSeal::getOrgId, orgId)
                        .eq(OrgSeal::getStatus, CommonConstants.STATUS_ENABLED)
                        .orderByAsc(OrgSeal::getId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (defaultSeal == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "No active electronic seal configured for organization");
        }
        return defaultSeal;
    }

    /**
     * Persist new immutable PDF version on disk first, compute SHA-256 over disk file, and save DB row.
     */
    private ContractVersion persistNewVersion(
            LaborContract contract,
            int nextVersionNo,
            String versionType,
            String versionStage,
            Long parentVersionId,
            Long amendmentId,
            boolean isFinal,
            byte[] pdfBytes,
            Long operatorUserId,
            LocalDateTime now
    ) {
        String persistedRef = storageService.writeContractPdfRef(
                contract.getContractNo(),
                nextVersionNo,
                pdfBytes
        );
        String fileHash = Sha256Utils.sha256Hex(pdfBytes);
        return insertVersionRow(
                contract,
                nextVersionNo,
                versionType,
                versionStage,
                parentVersionId,
                amendmentId,
                isFinal,
                persistedRef,
                pdfBytes.length,
                fileHash,
                operatorUserId,
                now
        );
    }

    /**
     * Insert a contract_version database record referencing an already-persisted PDF object or path.
     */
    private ContractVersion insertVersionRow(
            LaborContract contract,
            int versionNo,
            String versionType,
            String versionStage,
            Long parentVersionId,
            Long amendmentId,
            boolean isFinal,
            String persistedRef,
            long fileSize,
            String fileHash,
            Long operatorUserId,
            LocalDateTime now
    ) {
        ContractVersion version = new ContractVersion();
        version.setContractId(contract.getId());
        version.setVersionNo(versionNo);
        version.setVersionType(versionType);
        version.setVersionStage(versionStage);
        version.setParentVersionId(parentVersionId);
        version.setAmendmentId(amendmentId);
        version.setTemplateVersionHash(contract.getTemplateVersionHash());
        version.setFileName(storageService.extractFileName(persistedRef));
        version.setFilePath(persistedRef);
        version.setFileSize(fileSize);
        version.setFileHash(fileHash);
        version.setIsFinal(isFinal ? CommonConstants.FLAG_YES : CommonConstants.FLAG_NO);
        version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        version.setCreatedBy(operatorUserId);
        version.setCreatedAt(now);
        versionMapper.insert(version);
        return version;
    }

    /**
     * Persist an optional employee handwritten signature PNG into private object storage.
     */
    private String persistSignatureImageQuietly(Long orgId, String rawBase64) {
        if (!StringUtils.hasText(rawBase64)) {
            return null;
        }
        try {
            String payload = rawBase64.trim();
            int commaIdx = payload.indexOf(',');
            if (payload.startsWith("data:") && commaIdx > 0) {
                payload = payload.substring(commaIdx + 1);
            }
            byte[] pngBytes = java.util.Base64.getDecoder().decode(payload);
            if (pngBytes.length == 0 || pngBytes.length > 2 * 1024 * 1024) {
                return null;
            }
            String fileName = java.util.UUID.randomUUID().toString().replace("-", "") + ".png";
            return storageService.writeSignatureImageRef(orgId, fileName, pngBytes);
        } catch (RuntimeException ex) {
            log.warn("Optional handwritten signature persistence skipped: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * Insert an immutable sign_record audit trail entry (legacy overload without explicit box dimensions).
     */
    private void insertSignRecord(
            Long orgId,
            Long contractId,
            Long taskId,
            Long signerId,
            Long orgMemberId,
            Long userId,
            Long sealId,
            Long versionId,
            String signAction,
            String signType,
            String signatureImagePath,
            int stampPage,
            float stampX,
            float stampY,
            String signedFileHash,
            String comment,
            String clientIp,
            String userAgent,
            LocalDateTime now
    ) {
        insertSignRecord(
                orgId,
                contractId,
                taskId,
                signerId,
                orgMemberId,
                userId,
                sealId,
                versionId,
                signAction,
                signType,
                signatureImagePath,
                stampPage,
                stampX,
                stampY,
                null,
                null,
                signedFileHash,
                comment,
                clientIp,
                userAgent,
                now
        );
    }

    /**
     * Insert an immutable sign_record audit trail entry including optional normalized box dimensions.
     */
    private void insertSignRecord(
            Long orgId,
            Long contractId,
            Long taskId,
            Long signerId,
            Long orgMemberId,
            Long userId,
            Long sealId,
            Long versionId,
            String signAction,
            String signType,
            String signatureImagePath,
            int stampPage,
            float stampX,
            float stampY,
            Double stampWidth,
            Double stampHeight,
            String signedFileHash,
            String comment,
            String clientIp,
            String userAgent,
            LocalDateTime now
    ) {
        SignRecord record = new SignRecord();
        record.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        record.setOrgId(orgId);
        record.setContractId(contractId);
        record.setTaskId(taskId);
        record.setSignerId(signerId);
        record.setOrgMemberId(orgMemberId);
        record.setUserId(userId);
        record.setSealId(sealId);
        record.setVersionId(versionId);
        record.setSignAction(signAction);
        record.setSignType(signType);
        record.setSignatureImagePath(signatureImagePath);
        record.setStampPage(stampPage);
        record.setStampX((double) stampX);
        record.setStampY((double) stampY);
        record.setStampWidth(stampWidth);
        record.setStampHeight(stampHeight);
        record.setSignedFileHash(signedFileHash);
        record.setSignComment(comment);
        record.setClientIp(clientIp);
        record.setUserAgent(userAgent);
        record.setSignedAt(now);
        signRecordMapper.insert(record);
    }

    /**
     * Locate the first persisted sign field matching fieldType inside frozen contract signFieldsJson.
     */
    private SignFieldDTO findSignField(String signFieldsJson, String fieldType) {
        if (!StringUtils.hasText(signFieldsJson) || !StringUtils.hasText(fieldType)) {
            return null;
        }
        try {
            List<SignFieldDTO> fields = objectMapper.readValue(
                    signFieldsJson,
                    new TypeReference<List<SignFieldDTO>>() {
                    }
            );
            if (fields == null || fields.isEmpty()) {
                return null;
            }
            for (SignFieldDTO field : fields) {
                if (field != null && fieldType.equalsIgnoreCase(field.getFieldType())) {
                    return field;
                }
            }
            return null;
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "解析合同签名框配置失败", ex);
        }
    }

    /**
     * Load a sign task strictly belonging to orgId or throw NOT_FOUND.
     */
    private SignTask requireOrgTask(Long taskId, Long orgId) {
        SignTask task = signTaskMapper.selectOne(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getId, taskId)
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
        );
        if (task == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Sign task not found: " + taskId);
        }
        return task;
    }

    /**
     * Load a labor contract strictly belonging to orgId or throw NOT_FOUND.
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
     * Verify caller may read signing records for the target contract.
     */
    private void assertCanReadContract(LaborContract contract, Long currentUserId) {
        if (OrgContext.isActiveMember() && OrgContext.hasPermission(PermissionConstants.CONTRACT_VIEW_ALL)) {
            return;
        }
        if (currentUserId != null && Objects.equals(contract.getEmployeeUserId(), currentUserId)) {
            return;
        }
        Long matched = signerMapper.selectCount(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contract.getId())
                        .eq(ContractSigner::getUserId, currentUserId)
        );
        if (matched != null && matched > 0L) {
            return;
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "Access denied for contract signing records");
    }

    /**
     * Load original contract signing tasks (amendment_id IS NULL) ordered by signOrder.
     */
    private List<SignTask> loadOriginalTasks(Long contractId, Long orgId) {
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getContractId, contractId)
                        .isNull(SignTask::getAmendmentId)
                        .orderByAsc(SignTask::getSignOrder)
        );
        return tasks != null ? tasks : Collections.emptyList();
    }

    /**
     * Load tasks tied to a specific amendment proposal ordered by signOrder.
     */
    private List<SignTask> loadAmendmentTasks(Long amendmentId, Long orgId) {
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getAmendmentId, amendmentId)
                        .orderByAsc(SignTask::getSignOrder)
        );
        return tasks != null ? tasks : Collections.emptyList();
    }

    /**
     * Load the highest version number record for a contract or throw NOT_FOUND.
     */
    private ContractVersion requireLatestVersion(Long contractId) {
        ContractVersion latestVersion = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (latestVersion == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Previous contract PDF version not found");
        }
        return latestVersion;
    }

    /**
     * Find the next WAITING task strictly following the current sign_order.
     */
    private SignTask findNextWaitingTask(List<SignTask> allTasks, Integer currentOrder) {
        if (currentOrder == null) {
            return null;
        }
        for (SignTask task : allTasks) {
            if (task.getSignOrder() != null
                    && task.getSignOrder() > currentOrder
                    && ContractWorkflowConstants.TASK_STATUS_WAITING.equals(task.getTaskStatus())) {
                return task;
            }
        }
        return null;
    }

    /**
     * Generate a unique task number for an amendment task.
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
