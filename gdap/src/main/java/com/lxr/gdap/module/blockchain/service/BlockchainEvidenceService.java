package com.lxr.gdap.module.blockchain.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxr.gdap.blockchain.AnchorRequest;
import com.lxr.gdap.blockchain.AnchorResult;
import com.lxr.gdap.blockchain.ChainEvidenceDTO;
import com.lxr.gdap.blockchain.EvidenceChainGateway;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.PageParamUtils;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.blockchain.dto.EvidenceAnchorResponse;
import com.lxr.gdap.module.blockchain.dto.VerifyResponse;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.entity.VerifyRecord;
import com.lxr.gdap.module.blockchain.mapper.BlockchainRecordMapper;
import com.lxr.gdap.module.blockchain.mapper.VerifyRecordMapper;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.ContractVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.security.OrgContext;
import com.lxr.gdap.security.SecurityUtils;
import com.lxr.gdap.storage.FileStorageGateway;
import com.lxr.gdap.storage.StorageUriUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Multi-tenant blockchain evidence anchoring and anti-tampering verification service
 * covering template versions, original contracts, amendments, and append-only chain history.
 */
@Service
public class BlockchainEvidenceService {

    private static final Pattern LOWER_HEX_SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    private final EvidenceChainGateway chainGateway;
    private final LaborContractMapper contractMapper;
    private final ContractVersionMapper versionMapper;
    private final ContractSignerMapper signerMapper;
    private final BlockchainRecordMapper blockchainRecordMapper;
    private final VerifyRecordMapper verifyRecordMapper;
    private final CacheSupportService cacheSupportService;
    private final NotificationService notificationService;
    private final GdapProperties properties;
    private FileStorageGateway storageGateway;

    /**
     * Construct blockchain evidence service with storage gateway, mappers, and collaborators.
     */
    @Autowired
    public BlockchainEvidenceService(
            EvidenceChainGateway chainGateway,
            LaborContractMapper contractMapper,
            ContractVersionMapper versionMapper,
            ContractSignerMapper signerMapper,
            BlockchainRecordMapper blockchainRecordMapper,
            VerifyRecordMapper verifyRecordMapper,
            CacheSupportService cacheSupportService,
            NotificationService notificationService,
            GdapProperties properties,
            FileStorageGateway storageGateway
    ) {
        this(
                chainGateway,
                contractMapper,
                versionMapper,
                signerMapper,
                blockchainRecordMapper,
                verifyRecordMapper,
                cacheSupportService,
                notificationService,
                properties
        );
        this.storageGateway = storageGateway;
    }

    /**
     * Backward-compatible constructor defaulting file reads to local disk for standalone unit tests.
     */
    public BlockchainEvidenceService(
            EvidenceChainGateway chainGateway,
            LaborContractMapper contractMapper,
            ContractVersionMapper versionMapper,
            ContractSignerMapper signerMapper,
            BlockchainRecordMapper blockchainRecordMapper,
            VerifyRecordMapper verifyRecordMapper,
            CacheSupportService cacheSupportService,
            NotificationService notificationService,
            GdapProperties properties
    ) {
        this.chainGateway           = chainGateway;
        this.contractMapper         = contractMapper;
        this.versionMapper          = versionMapper;
        this.signerMapper           = signerMapper;
        this.blockchainRecordMapper = blockchainRecordMapper;
        this.verifyRecordMapper     = verifyRecordMapper;
        this.cacheSupportService    = cacheSupportService;
        this.notificationService    = notificationService;
        this.properties             = properties;
    }

    /**
     * Anchor a published template version SHA-256 digest onto the blockchain and record its receipt.
     */
    @Transactional(rollbackFor = Exception.class)
    public EvidenceAnchorResponse anchorTemplateVersion(
            Long orgId,
            Long templateVersionId,
            String templateCode,
            Integer versionNo,
            String templateFileHash,
            Long operatorUserId
    ) {
        long apiStartNanos = System.nanoTime();
        validateTemplateAnchorArgs(orgId, templateVersionId, templateCode, versionNo, templateFileHash);

        // Enforce tenant isolation when an org context is bound to the request thread
        enforceOrgBoundaryIfBound(orgId, "Template version does not belong to current organization");

        String normalizedCode = templateCode.trim();
        String normalizedHash = templateFileHash.trim().toLowerCase();

        // Reject duplicate anchoring of an already confirmed template version
        Long existingCount = blockchainRecordMapper.selectCount(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getBizType, ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                        .eq(BlockchainRecord::getTemplateVersionId, templateVersionId)
                        .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
        );
        if (existingCount != null && existingCount > 0L) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Template version is already anchored on chain: " + templateVersionId
            );
        }

        // Submit anchorTemplate transaction and measure pure chain round-trip duration
        String signerSummary = "ORG:" + orgId + ":USER:" + (operatorUserId == null ? "" : operatorUserId);
        AnchorRequest anchorRequest = AnchorRequest.builder()
                .orgId(orgId)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                .templateCode(normalizedCode)
                .templateVersionNo(versionNo)
                .versionNo(versionNo)
                .fileHash(normalizedHash)
                .signerSummary(signerSummary)
                .build();

        long pureStartNanos = System.nanoTime();
        AnchorResult anchorResult = chainGateway.anchorTemplate(anchorRequest);
        long pureChainMs = Math.max(0L, (System.nanoTime() - pureStartNanos) / CommonConstants.NANOS_PER_MILLI);
        long totalApiMs = Math.max(0L, (System.nanoTime() - apiStartNanos) / CommonConstants.NANOS_PER_MILLI);

        // Persist immutable template evidence record and invalidate tenant dashboard cache
        LocalDateTime now = LocalDateTime.now();
        String bizCode = normalizedCode + ":" + versionNo;
        BlockchainRecord record = persistTemplateBlockchainRecord(
                orgId,
                templateVersionId,
                bizCode,
                versionNo,
                normalizedHash,
                anchorResult,
                pureChainMs,
                totalApiMs,
                operatorUserId,
                now
        );
        evictDashboardCache(orgId);

        if (notificationService != null && operatorUserId != null) {
            String shortTx = formatShortHash(record.getTxHash());
            String content = "原件「" + normalizedCode + "」v" + versionNo + " 已完成链上锚定";
            if (StringUtils.hasText(shortTx)) {
                content = content + "，存证交易：" + shortTx;
            }
            content = content + "。";
            notificationService.sendAsync(
                    operatorUserId,
                    orgId,
                    null,
                    ContractWorkflowConstants.NOTIFY_BIZ_TEMPLATE_PUBLISHED,
                    templateVersionId,
                    "/contracts",
                    "合同原件已发布上链",
                    content
            );
        }

        return buildAnchorResponse(record, null, null);
    }

    /**
     * Anchor a specific finalized contract, amendment, or renewal version onto the blockchain with chain linkage.
     */
    @Transactional(rollbackFor = Exception.class)
    public EvidenceAnchorResponse anchorContractVersion(
            Long contractId,
            Long versionId,
            String recordType,
            String prevEvidenceId,
            Long operatorUserId
    ) {
        long apiStartNanos = System.nanoTime();

        // Load contract and target version while checking tenant boundary
        LaborContract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Labor contract not found: " + contractId);
        }
        enforceOrgBoundaryIfBound(contract.getOrgId(), "Contract does not belong to current organization");

        ContractVersion targetVersion = versionMapper.selectById(versionId);
        if (targetVersion == null || !Objects.equals(targetVersion.getContractId(), contractId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract version not found: " + versionId);
        }

        String effectiveRecordType = resolveRecordType(recordType, targetVersion.getVersionType());
        String effectivePrevEvidenceId = validateVersionAnchorPreconditions(
                contract,
                targetVersion,
                effectiveRecordType,
                prevEvidenceId
        );
        String signerSummary = buildSignerSummary(contractId);

        // Strictly compute SHA-256 from persisted PDF object (S3 or local disk) before anchoring
        long pureStartNanos = System.nanoTime();
        String diskFileHash;
        if (storageGateway != null) {
            byte[] persistedBytes = storageGateway.readRequired(targetVersion.getFilePath());
            diskFileHash = Sha256Utils.sha256Hex(persistedBytes);
        } else {
            if (StorageUriUtils.isS3Uri(targetVersion.getFilePath())) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "S3 storage gateway unavailable");
            }
            Path persistedFile = Paths.get(targetVersion.getFilePath()).toAbsolutePath().normalize();
            diskFileHash = Sha256Utils.sha256Hex(persistedFile);
        }
        if (!Objects.equals(diskFileHash, targetVersion.getFileHash())) {
            throw new BusinessException(
                    ResultCode.CONFLICT,
                    "Persisted PDF hash mismatch detected before anchoring; aborting on-chain write"
            );
        }

        // Resolve template anchor metadata from existing TEMPLATE blockchain_record when available
        TemplateAnchorMeta templateMeta = resolveTemplateAnchorMeta(contract, targetVersion);
        String bizType = ContractWorkflowConstants.VERSION_TYPE_AMENDMENT.equals(effectiveRecordType)
                ? ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT
                : ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT;

        AnchorRequest anchorRequest = AnchorRequest.builder()
                .orgId(contract.getOrgId())
                .bizType(bizType)
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .versionId(targetVersion.getId())
                .versionNo(targetVersion.getVersionNo())
                .templateCode(templateMeta.templateCode())
                .templateVersionNo(templateMeta.templateVersionNo())
                .templateHash(templateMeta.templateHash())
                .recordType(effectiveRecordType)
                .prevEvidenceId(effectivePrevEvidenceId)
                .fileHash(diskFileHash)
                .signerSummary(signerSummary)
                .build();

        AnchorResult anchorResult = chainGateway.anchorEvidence(anchorRequest);
        long pureChainMs = Math.max(0L, (System.nanoTime() - pureStartNanos) / CommonConstants.NANOS_PER_MILLI);
        long totalApiMs = Math.max(0L, (System.nanoTime() - apiStartNanos) / CommonConstants.NANOS_PER_MILLI);

        // Persist append-only blockchain record, update version and contract header pointers, and notify initiator
        LocalDateTime now = LocalDateTime.now();
        BlockchainRecord record = persistContractBlockchainRecord(
                contract,
                targetVersion,
                bizType,
                templateMeta.templateHash(),
                effectivePrevEvidenceId,
                diskFileHash,
                anchorResult,
                pureChainMs,
                totalApiMs,
                operatorUserId,
                now
        );
        lockAnchoredContractState(contract, targetVersion, record.getEvidenceId(), diskFileHash, now);
        evictDashboardCache(contract.getOrgId());

        // Personal contracts notify both parties directly with /personal/contracts/{id} links
        boolean isPersonal = ContractWorkflowConstants.SCOPE_PERSONAL.equals(contract.getScopeType());
        if (!isPersonal && notificationService != null && contract.getInitiatorId() != null) {
            String shortTx = formatShortHash(record.getTxHash());
            String contractLabel = StringUtils.hasText(contract.getTitle())
                    ? "《" + contract.getTitle() + "》（" + contract.getContractNo() + "）"
                    : "（" + contract.getContractNo() + "）";
            String content = "合同" + contractLabel + "已完成定稿上链存证";
            if (StringUtils.hasText(shortTx)) {
                content = content + "，存证交易：" + shortTx;
            }
            content = content + "。";
            notificationService.sendAsync(
                    contract.getInitiatorId(),
                    contract.getOrgId(),
                    null,
                    ContractWorkflowConstants.NOTIFY_BIZ_CONTRACT_ON_CHAIN,
                    contract.getId(),
                    "/contracts/detail/" + contract.getId(),
                    "合同已上链存证",
                    content
            );
        }

        return buildAnchorResponse(record, contract.getId(), contract.getContractNo());
    }

    /**
     * Format a blockchain transaction hash into a compact readable summary.
     */
    private String formatShortHash(String rawHash) {
        if (!StringUtils.hasText(rawHash)) {
            return "";
        }
        String value = rawHash.trim();
        if (value.length() <= 20) {
            return value;
        }
        return value.substring(0, 10) + "…" + value.substring(value.length() - 6);
    }

    /**
     * Resolve effectiveVersionId or latest FINAL_SIGNED version for a contract and delegate to anchorContractVersion.
     */
    @Transactional(rollbackFor = Exception.class)
    public EvidenceAnchorResponse anchorFinalVersion(Long contractId, Long operatorUserId) {
        LaborContract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Labor contract not found: " + contractId);
        }
        enforceOrgBoundaryIfBound(contract.getOrgId(), "Contract does not belong to current organization");

        // Prefer unanchored effectiveVersionId, otherwise resolve latest FINAL_SIGNED or is_final=1 version
        ContractVersion targetVersion = resolveTargetFinalVersion(contract);
        if (targetVersion == null) {
            throw new BusinessException(ResultCode.CONFLICT, "Final signed PDF version does not exist yet");
        }

        String recordType = resolveRecordType(null, targetVersion.getVersionType());
        String prevEvidenceId = ContractWorkflowConstants.VERSION_TYPE_ORIGINAL.equals(recordType)
                ? null
                : contract.getLatestEvidenceId();
        return anchorContractVersion(contractId, targetVersion.getId(), recordType, prevEvidenceId, operatorUserId);
    }

    /**
     * Return append-only confirmed blockchain evidence history for a contract ordered chronologically.
     */
    public List<BlockchainRecord> getContractChainHistory(Long contractId) {
        LaborContract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Labor contract not found: " + contractId);
        }
        enforceOrgBoundaryIfBound(contract.getOrgId(), "Contract does not belong to current organization");

        return blockchainRecordMapper.selectList(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getContractId, contractId)
                        .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                        .orderByAsc(BlockchainRecord::getVersionNo)
                        .orderByAsc(BlockchainRecord::getAnchoredAt)
                        .orderByAsc(BlockchainRecord::getId)
        );
    }

    /**
     * Verify an uploaded PDF byte array against persisted and on-chain SHA-256 evidence records (by optional contractId).
     */
    public VerifyResponse verifyUploadedFile(
            Long contractId,
            String fileName,
            byte[] uploadedBytes,
            Long verifierUserId,
            String clientIp
    ) {
        return verifyUploadedFile(contractId, null, fileName, uploadedBytes, verifierUserId, clientIp);
    }

    /**
     * Verify an uploaded PDF byte array against persisted and on-chain SHA-256 evidence records,
     * supporting optional contractId or business contractNo lookup and unauthenticated public verification.
     */
    public VerifyResponse verifyUploadedFile(
            Long contractId,
            String contractNo,
            String fileName,
            byte[] uploadedBytes,
            Long verifierUserId,
            String clientIp
    ) {
        long apiStartNanos = System.nanoTime();
        if (uploadedBytes == null || uploadedBytes.length == 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Uploaded file bytes must not be empty");
        }

        // Resolve optional contractNo into contract primary key while keeping contractId backward compatible
        String normalizedContractNo = StringUtils.hasText(contractNo) ? contractNo.trim() : null;
        LaborContract contract = resolveContractForVerification(contractId, normalizedContractNo);
        Long effectiveContractId = contractId != null
                ? contractId
                : (contract != null ? contract.getId() : null);

        // Compute SHA-256 of uploaded bytes and guard rapid duplicate requests with short lock
        long pureStartNanos = System.nanoTime();
        String uploadedHash = Sha256Utils.sha256Hex(uploadedBytes);
        String lockKey = buildVerifyLockKey(effectiveContractId, normalizedContractNo, uploadedHash);
        boolean locked = cacheSupportService.tryAcquireLock(
                lockKey,
                String.valueOf(System.currentTimeMillis()),
                properties.getRedis().getVerifyLockSeconds()
        );
        if (!locked) {
            throw new BusinessException(
                    ResultCode.CONFLICT,
                    "Duplicate verification request in progress; please retry shortly"
            );
        }

        try {
            // Resolve anchored database record and live on-chain evidence snapshot
            boolean hasExplicitFilter = effectiveContractId != null || normalizedContractNo != null;
            BlockchainRecord dbRecord = resolveBlockchainRecord(effectiveContractId, hasExplicitFilter, uploadedHash);
            if (contract == null && dbRecord != null && dbRecord.getContractId() != null) {
                contract = contractMapper.selectById(dbRecord.getContractId());
            }

            ChainEvidenceDTO chainEvidence = resolveChainEvidence(contract, dbRecord, normalizedContractNo, uploadedHash);
            VerificationVerdict verdict = evaluateVerification(uploadedHash, dbRecord, chainEvidence);
            long pureVerifyMs = Math.max(0L, (System.nanoTime() - pureStartNanos) / CommonConstants.NANOS_PER_MILLI);
            long totalApiMs = Math.max(0L, (System.nanoTime() - apiStartNanos) / CommonConstants.NANOS_PER_MILLI);

            // Persist verification audit record and return structured verdict payload
            LocalDateTime now = LocalDateTime.now();
            String verifyTargetType = resolveVerifyTargetType(dbRecord, chainEvidence);
            VerifyRecord verifyRecord = persistVerifyRecord(
                    contract,
                    dbRecord,
                    verifyTargetType,
                    verifierUserId,
                    fileName,
                    uploadedHash,
                    verdict,
                    pureVerifyMs,
                    totalApiMs,
                    clientIp,
                    now
            );

            String resolvedContractNo = contract != null ? contract.getContractNo() : normalizedContractNo;
            boolean hasChain = chainEvidence != null && chainEvidence.isExists();
            return VerifyResponse.builder()
                    .verifyRecordId(verifyRecord.getId())
                    .orgId(verifyRecord.getOrgId())
                    .verifyTargetType(verifyTargetType)
                    .contractId(verifyRecord.getContractId())
                    .contractNo(resolvedContractNo)
                    .templateVersionId(verifyRecord.getTemplateVersionId())
                    .evidenceId(dbRecord != null ? dbRecord.getEvidenceId() : (hasChain ? chainEvidence.getEvidenceId() : null))
                    .versionNo(dbRecord != null ? dbRecord.getVersionNo() : (hasChain ? chainEvidence.getVersionNo() : null))
                    .prevEvidenceId(dbRecord != null ? dbRecord.getPrevEvidenceId() : null)
                    .templateHash(dbRecord != null ? dbRecord.getTemplateHash() : null)
                    .chainTemplateHash(hasChain ? chainEvidence.getTemplateHash() : null)
                    .chainPrevEvidenceId(hasChain ? chainEvidence.getPrevEvidenceId() : null)
                    .verifyResult(verdict.result())
                    .uploadedFileName(fileName)
                    .uploadedFileHash(uploadedHash)
                    .expectedFileHash(verdict.expectedHash())
                    .chainFileHash(hasChain ? chainEvidence.getFileHash() : null)
                    .chainMode(chainGateway.getChainMode())
                    .txHash(dbRecord != null ? dbRecord.getTxHash() : null)
                    .blockNumber(dbRecord != null ? dbRecord.getBlockNumber() : null)
                    .pureVerifyMs(pureVerifyMs)
                    .totalApiMs(totalApiMs)
                    .detailMessage(verdict.detail())
                    .verifiedAt(now)
                    .build();
        } finally {
            cacheSupportService.delete(lockKey);
        }
    }

    /**
     * Evaluate verification outcome strictly across fileHash, templateHash, and prevEvidenceId linkage.
     */
    public VerificationVerdict evaluateVerification(
            String uploadedHash,
            BlockchainRecord dbRecord,
            ChainEvidenceDTO chainEvidence
    ) {
        boolean hasDb = dbRecord != null
                && ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(dbRecord.getChainStatus());
        boolean hasChain = chainEvidence != null && chainEvidence.isExists();

        // Invariant: without any anchored evidence, never classify as MATCHED
        if (!hasDb && !hasChain) {
            return new VerificationVerdict(
                    ContractWorkflowConstants.VERIFY_RESULT_NOT_FOUND,
                    null,
                    "No confirmed blockchain evidence record found for verification"
            );
        }

        // Cross-check DB record against live chain evidence for fileHash, templateHash, and prevEvidenceId
        if (hasDb && hasChain) {
            if (!equalsIgnoreCaseSafe(dbRecord.getFileHash(), chainEvidence.getFileHash())) {
                return new VerificationVerdict(
                        ContractWorkflowConstants.VERIFY_RESULT_CHAIN_MISMATCH,
                        chainEvidence.getFileHash(),
                        "Database evidence hash disagrees with live blockchain state"
                );
            }
            if (!equalsOptionalIgnoreCase(dbRecord.getTemplateHash(), chainEvidence.getTemplateHash())) {
                return new VerificationVerdict(
                        ContractWorkflowConstants.VERIFY_RESULT_CHAIN_MISMATCH,
                        chainEvidence.getFileHash(),
                        "Database templateHash disagrees with live blockchain state"
                );
            }
            if (!equalsOptionalIgnoreCase(dbRecord.getPrevEvidenceId(), chainEvidence.getPrevEvidenceId())) {
                return new VerificationVerdict(
                        ContractWorkflowConstants.VERIFY_RESULT_CHAIN_MISMATCH,
                        chainEvidence.getFileHash(),
                        "Database prevEvidenceId disagrees with live blockchain state"
                );
            }
        }

        String authoritativeHash = hasChain ? chainEvidence.getFileHash() : dbRecord.getFileHash();
        if (equalsIgnoreCaseSafe(authoritativeHash, uploadedHash)) {
            return new VerificationVerdict(
                    ContractWorkflowConstants.VERIFY_RESULT_MATCHED,
                    authoritativeHash,
                    "Uploaded file SHA-256 matches confirmed on-chain evidence"
            );
        }

        return new VerificationVerdict(
                ContractWorkflowConstants.VERIFY_RESULT_TAMPERED,
                authoritativeHash,
                "Uploaded file SHA-256 differs from anchored on-chain evidence (file tampered)"
        );
    }

    /**
     * Fetch the latest confirmed blockchain evidence record for a specific contract within tenant scope.
     */
    public BlockchainRecord getEvidenceByContractId(Long contractId) {
        BlockchainRecord record = blockchainRecordMapper.selectOne(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getContractId, contractId)
                        .orderByDesc(BlockchainRecord::getVersionNo)
                        .orderByDesc(BlockchainRecord::getCreatedAt)
                        .orderByDesc(BlockchainRecord::getId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (record == null) {
            throw new BusinessException(
                    ResultCode.NOT_FOUND,
                    "Blockchain evidence not found for contract: " + contractId
            );
        }
        enforceOrgBoundaryIfBound(record.getOrgId(), "Blockchain evidence does not belong to current organization");
        return record;
    }

    /**
     * Paginate blockchain anchoring records strictly scoped to the active X-Org-Id tenant.
     */
    public PageResult<BlockchainRecord> pageBlockchainRecords(long pageNum, long pageSize) {
        Long orgId = OrgContext.requireOrgId();
        Page<BlockchainRecord> page = blockchainRecordMapper.selectPage(
                PageParamUtils.buildPage(pageNum, pageSize),
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getOrgId, orgId)
                        .orderByDesc(BlockchainRecord::getCreatedAt)
                        .orderByDesc(BlockchainRecord::getId)
        );
        return PageResult.of(page);
    }

    /**
     * Paginate verification history records scoped by active organization or current authenticated user.
     */
    public PageResult<VerifyRecord> pageVerifyRecords(Long contractId, long pageNum, long pageSize) {
        LambdaQueryWrapper<VerifyRecord> wrapper = new LambdaQueryWrapper<VerifyRecord>()
                .orderByDesc(VerifyRecord::getVerifiedAt)
                .orderByDesc(VerifyRecord::getId);

        Long orgId = OrgContext.getOrgIdOrNull();
        if (orgId != null) {
            wrapper.eq(VerifyRecord::getOrgId, orgId);
        } else {
            Long currentUserId = SecurityUtils.getCurrentUserIdOrNull();
            if (currentUserId == null) {
                throw new BusinessException(ResultCode.UNAUTHORIZED, "Authentication required");
            }
            wrapper.eq(VerifyRecord::getVerifierUserId, currentUserId);
        }

        if (contractId != null) {
            wrapper.eq(VerifyRecord::getContractId, contractId);
        }

        Page<VerifyRecord> page = verifyRecordMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        return PageResult.of(page);
    }

    /**
     * Validate mandatory inputs before submitting a template version anchor transaction.
     */
    private void validateTemplateAnchorArgs(
            Long orgId,
            Long templateVersionId,
            String templateCode,
            Integer versionNo,
            String templateFileHash
    ) {
        if (orgId == null || orgId <= 0L) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive orgId is required for template anchoring");
        }
        if (templateVersionId == null || templateVersionId <= 0L) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive templateVersionId is required");
        }
        if (!StringUtils.hasText(templateCode)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "templateCode is required for template anchoring");
        }
        if (versionNo == null || versionNo <= 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive template versionNo is required");
        }
        if (!StringUtils.hasText(templateFileHash)
                || !LOWER_HEX_SHA256.matcher(templateFileHash.trim().toLowerCase()).matches()) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "templateFileHash must be a 64-character SHA-256 hex digest"
            );
        }
    }

    /**
     * Enforce tenant boundary when an active OrgContext is present on the current thread.
     */
    private void enforceOrgBoundaryIfBound(Long resourceOrgId, String message) {
        Long currentOrgId = OrgContext.getOrgIdOrNull();
        if (currentOrgId != null && !Objects.equals(currentOrgId, resourceOrgId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, message);
        }
    }

    /**
     * Resolve effective final version to anchor for legacy anchorFinalVersion callers.
     */
    private ContractVersion resolveTargetFinalVersion(LaborContract contract) {
        if (contract.getEffectiveVersionId() != null) {
            ContractVersion effective = versionMapper.selectById(contract.getEffectiveVersionId());
            if (effective != null
                    && !ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(effective.getChainStatus())) {
                return effective;
            }
        }

        ContractVersion latestFinalStage = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contract.getId())
                        .eq(ContractVersion::getVersionStage, ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (latestFinalStage != null) {
            return latestFinalStage;
        }

        return versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contract.getId())
                        .eq(ContractVersion::getIsFinal, CommonConstants.FLAG_YES)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Validate version immutability and resolve expected prevEvidenceId linkage.
     */
    private String validateVersionAnchorPreconditions(
            LaborContract contract,
            ContractVersion targetVersion,
            String recordType,
            String requestedPrevEvidenceId
    ) {
        if (ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(targetVersion.getChainStatus())
                || StringUtils.hasText(targetVersion.getChainEvidenceId())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Contract version is already anchored and confirmed on chain: " + targetVersion.getId()
            );
        }

        Long versionRecordCount = blockchainRecordMapper.selectCount(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getVersionId, targetVersion.getId())
                        .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
        );
        if (versionRecordCount != null && versionRecordCount > 0L) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Confirmed blockchain evidence already exists for version: " + targetVersion.getId()
            );
        }

        BlockchainRecord latestConfirmed = blockchainRecordMapper.selectOne(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getContractId, contract.getId())
                        .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                        .orderByDesc(BlockchainRecord::getVersionNo)
                        .orderByDesc(BlockchainRecord::getAnchoredAt)
                        .orderByDesc(BlockchainRecord::getId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );

        String trimmedPrev = StringUtils.hasText(requestedPrevEvidenceId) ? requestedPrevEvidenceId.trim() : null;
        if (ContractWorkflowConstants.VERSION_TYPE_ORIGINAL.equals(recordType)) {
            if (latestConfirmed != null) {
                throw new BusinessException(
                        ResultCode.CONTRACT_IMMUTABLE,
                        "Original contract is already anchored on chain: " + contract.getContractNo()
                );
            }
            if (trimmedPrev != null) {
                throw new BusinessException(
                        ResultCode.CONTRACT_IMMUTABLE,
                        "Original contract prevEvidenceId must be empty"
                );
            }
            return null;
        }

        if (latestConfirmed == null) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Base evidence missing for amendment/renewal anchoring: " + contract.getContractNo()
            );
        }

        String effectivePrev = trimmedPrev != null ? trimmedPrev : latestConfirmed.getEvidenceId();
        if (!Objects.equals(effectivePrev, latestConfirmed.getEvidenceId())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "prevEvidenceId does not match latest anchored evidence: " + latestConfirmed.getEvidenceId()
            );
        }
        return effectivePrev;
    }

    /**
     * Resolve and validate recordType value (ORIGINAL, AMENDMENT, or RENEWAL).
     */
    private String resolveRecordType(String requestedType, String versionType) {
        String candidate = StringUtils.hasText(requestedType)
                ? requestedType.trim()
                : (StringUtils.hasText(versionType) ? versionType.trim() : ContractWorkflowConstants.VERSION_TYPE_ORIGINAL);
        boolean supported = ContractWorkflowConstants.VERSION_TYPE_ORIGINAL.equals(candidate)
                || ContractWorkflowConstants.VERSION_TYPE_AMENDMENT.equals(candidate)
                || ContractWorkflowConstants.VERSION_TYPE_RENEWAL.equals(candidate);
        if (!supported) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported evidence recordType: " + candidate);
        }
        return candidate;
    }

    /**
     * Resolve template anchor metadata from confirmed TEMPLATE blockchain_record when linked.
     */
    private TemplateAnchorMeta resolveTemplateAnchorMeta(LaborContract contract, ContractVersion version) {
        String templateHash = StringUtils.hasText(version.getTemplateVersionHash())
                ? version.getTemplateVersionHash().trim().toLowerCase()
                : (StringUtils.hasText(contract.getTemplateVersionHash())
                        ? contract.getTemplateVersionHash().trim().toLowerCase()
                        : null);
        String templateCode = "";
        int templateVersionNo = 0;

        if (contract.getTemplateVersionId() != null) {
            BlockchainRecord templateRecord = blockchainRecordMapper.selectOne(
                    new LambdaQueryWrapper<BlockchainRecord>()
                            .eq(BlockchainRecord::getBizType, ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                            .eq(BlockchainRecord::getTemplateVersionId, contract.getTemplateVersionId())
                            .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                            .orderByDesc(BlockchainRecord::getAnchoredAt)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (templateRecord != null) {
                templateCode = extractTemplateCode(templateRecord.getBizCode());
                templateVersionNo = templateRecord.getVersionNo() != null ? templateRecord.getVersionNo() : 0;
                if (templateHash == null && StringUtils.hasText(templateRecord.getFileHash())) {
                    templateHash = templateRecord.getFileHash().trim().toLowerCase();
                }
            }
        }
        return new TemplateAnchorMeta(templateCode, templateVersionNo, templateHash);
    }

    /**
     * Format ordered signer summary metadata for on-chain anchoring.
     */
    private String buildSignerSummary(Long contractId) {
        List<ContractSigner> signers = signerMapper.selectList(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .orderByAsc(ContractSigner::getSignOrder)
        );
        if (signers == null || signers.isEmpty()) {
            return "";
        }
        return signers.stream()
                .map(s -> s.getSignOrder() + ":" + s.getSignerRole() + ":" + s.getSignerName())
                .collect(Collectors.joining(";"));
    }

    /**
     * Insert blockchain_record row for a published template version anchor receipt.
     */
    private BlockchainRecord persistTemplateBlockchainRecord(
            Long orgId,
            Long templateVersionId,
            String bizCode,
            Integer versionNo,
            String fileHash,
            AnchorResult anchorResult,
            long pureChainMs,
            long totalApiMs,
            Long operatorUserId,
            LocalDateTime now
    ) {
        BlockchainRecord record = new BlockchainRecord();
        record.setOrgId(orgId);
        record.setBizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE);
        record.setBizId(templateVersionId);
        record.setBizCode(bizCode);
        record.setContractId(null);
        record.setVersionId(null);
        record.setTemplateVersionId(templateVersionId);
        record.setTemplateHash(fileHash);
        record.setPrevEvidenceId(null);
        record.setVersionNo(versionNo);
        record.setEvidenceId(anchorResult.getEvidenceId());
        record.setFileHash(fileHash);
        record.setChainMode(anchorResult.getChainMode());
        record.setNetworkName(anchorResult.getNetworkName());
        record.setGroupId(anchorResult.getGroupId());
        record.setContractAddress(anchorResult.getContractAddress());
        record.setTxHash(anchorResult.getTxHash());
        record.setBlockNumber(anchorResult.getBlockNumber());
        record.setBlockHash(anchorResult.getBlockHash());
        record.setChainStatus(anchorResult.getChainStatus());
        record.setPureChainMs(pureChainMs);
        record.setTotalApiMs(totalApiMs);
        record.setRawReceipt(anchorResult.getRawReceipt());
        record.setAnchoredBy(operatorUserId);
        record.setAnchoredAt(anchorResult.getAnchoredAt() != null ? anchorResult.getAnchoredAt() : now);
        record.setCreatedAt(now);
        blockchainRecordMapper.insert(record);
        return record;
    }

    /**
     * Insert blockchain_record row for an original contract, amendment, or renewal anchor receipt.
     */
    private BlockchainRecord persistContractBlockchainRecord(
            LaborContract contract,
            ContractVersion version,
            String bizType,
            String templateHash,
            String prevEvidenceId,
            String diskFileHash,
            AnchorResult anchorResult,
            long pureChainMs,
            long totalApiMs,
            Long operatorUserId,
            LocalDateTime now
    ) {
        BlockchainRecord record = new BlockchainRecord();
        record.setOrgId(contract.getOrgId());
        record.setBizType(bizType);
        record.setBizId(version.getId());
        record.setBizCode(contract.getContractNo());
        record.setContractId(contract.getId());
        record.setVersionId(version.getId());
        record.setTemplateVersionId(contract.getTemplateVersionId());
        record.setTemplateHash(templateHash);
        record.setPrevEvidenceId(prevEvidenceId);
        record.setVersionNo(version.getVersionNo());
        record.setEvidenceId(anchorResult.getEvidenceId());
        record.setFileHash(diskFileHash);
        record.setChainMode(anchorResult.getChainMode());
        record.setNetworkName(anchorResult.getNetworkName());
        record.setGroupId(anchorResult.getGroupId());
        record.setContractAddress(anchorResult.getContractAddress());
        record.setTxHash(anchorResult.getTxHash());
        record.setBlockNumber(anchorResult.getBlockNumber());
        record.setBlockHash(anchorResult.getBlockHash());
        record.setChainStatus(anchorResult.getChainStatus());
        record.setPureChainMs(pureChainMs);
        record.setTotalApiMs(totalApiMs);
        record.setRawReceipt(anchorResult.getRawReceipt());
        record.setAnchoredBy(operatorUserId);
        record.setAnchoredAt(anchorResult.getAnchoredAt() != null ? anchorResult.getAnchoredAt() : now);
        record.setCreatedAt(now);
        blockchainRecordMapper.insert(record);
        return record;
    }

    /**
     * Lock anchored version and advance contract header pointers to the latest confirmed on-chain evidence.
     */
    private void lockAnchoredContractState(
            LaborContract contract,
            ContractVersion version,
            String evidenceId,
            String diskFileHash,
            LocalDateTime now
    ) {
        version.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
        version.setChainEvidenceId(evidenceId);
        versionMapper.updateById(version);

        contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN);
        contract.setEffectiveVersionId(version.getId());
        contract.setLatestEvidenceId(evidenceId);
        contract.setFinalFileHash(diskFileHash);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);
    }

    /**
     * Build structured EvidenceAnchorResponse from a persisted BlockchainRecord row.
     */
    private EvidenceAnchorResponse buildAnchorResponse(
            BlockchainRecord record,
            Long contractId,
            String contractNo
    ) {
        return EvidenceAnchorResponse.builder()
                .orgId(record.getOrgId())
                .bizType(record.getBizType())
                .bizId(record.getBizId())
                .bizCode(record.getBizCode())
                .contractId(contractId)
                .contractNo(contractNo)
                .versionId(record.getVersionId())
                .versionNo(record.getVersionNo())
                .templateVersionId(record.getTemplateVersionId())
                .templateHash(record.getTemplateHash())
                .prevEvidenceId(record.getPrevEvidenceId())
                .evidenceId(record.getEvidenceId())
                .fileHash(record.getFileHash())
                .chainMode(record.getChainMode())
                .networkName(record.getNetworkName())
                .txHash(record.getTxHash())
                .blockNumber(record.getBlockNumber())
                .chainStatus(record.getChainStatus())
                .pureChainMs(record.getPureChainMs())
                .totalApiMs(record.getTotalApiMs())
                .anchoredAt(record.getAnchoredAt())
                .build();
    }

    /**
     * Evict organization-scoped dashboard summary cache when cacheSupportService is available.
     */
    private void evictDashboardCache(Long orgId) {
        if (cacheSupportService != null) {
            cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
        }
    }

    /**
     * Resolve contract entity by contractId or business contractNo while rejecting conflicting inputs.
     */
    private LaborContract resolveContractForVerification(Long contractId, String normalizedContractNo) {
        if (contractId != null) {
            LaborContract contract = contractMapper.selectById(contractId);
            if (contract != null
                    && normalizedContractNo != null
                    && !normalizedContractNo.equalsIgnoreCase(contract.getContractNo())) {
                throw new BusinessException(
                        ResultCode.BAD_REQUEST,
                        "Provided contractId does not match contractNo: " + normalizedContractNo
                );
            }
            return contract;
        }
        if (normalizedContractNo != null) {
            return contractMapper.selectOne(
                    new LambdaQueryWrapper<LaborContract>()
                            .eq(LaborContract::getContractNo, normalizedContractNo)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
        }
        return null;
    }

    /**
     * Build idempotency lock key for uploaded file verification requests.
     */
    private String buildVerifyLockKey(Long effectiveContractId, String normalizedContractNo, String uploadedHash) {
        String lockTarget = effectiveContractId != null
                ? String.valueOf(effectiveContractId)
                : (normalizedContractNo != null ? normalizedContractNo : CacheKeyConstants.VERIFY_LOCK_ANY_TARGET);
        return CacheKeyConstants.VERIFY_LOCK_PREFIX + lockTarget + CacheKeyConstants.KEY_SEPARATOR + uploadedHash;
    }

    /**
     * Persist verification audit record tagged with orgId and verifyTargetType.
     */
    private VerifyRecord persistVerifyRecord(
            LaborContract contract,
            BlockchainRecord dbRecord,
            String verifyTargetType,
            Long verifierUserId,
            String fileName,
            String uploadedHash,
            VerificationVerdict verdict,
            long pureVerifyMs,
            long totalApiMs,
            String clientIp,
            LocalDateTime now
    ) {
        Long resolvedOrgId = contract != null
                ? contract.getOrgId()
                : (dbRecord != null ? dbRecord.getOrgId() : OrgContext.getOrgIdOrNull());

        VerifyRecord verifyRecord = new VerifyRecord();
        verifyRecord.setOrgId(resolvedOrgId);
        verifyRecord.setVerifyTargetType(verifyTargetType);
        verifyRecord.setContractId(contract != null ? contract.getId() : null);
        verifyRecord.setTemplateVersionId(dbRecord != null ? dbRecord.getTemplateVersionId() : null);
        verifyRecord.setBlockchainRecordId(dbRecord != null ? dbRecord.getId() : null);
        verifyRecord.setVerifierUserId(verifierUserId);
        verifyRecord.setVerifySource(ContractWorkflowConstants.VERIFY_SOURCE_UPLOAD_FILE);
        verifyRecord.setUploadedFileName(fileName);
        verifyRecord.setUploadedFileHash(uploadedHash);
        verifyRecord.setExpectedFileHash(verdict.expectedHash());
        verifyRecord.setVerifyResult(verdict.result());
        verifyRecord.setChainMode(chainGateway.getChainMode());
        verifyRecord.setPureVerifyMs(pureVerifyMs);
        verifyRecord.setTotalApiMs(totalApiMs);
        verifyRecord.setDetailMessage(verdict.detail());
        verifyRecord.setClientIp(clientIp);
        verifyRecord.setVerifiedAt(now);
        verifyRecordMapper.insert(verifyRecord);
        return verifyRecord;
    }

    /**
     * Resolve confirmed database record by contractId (preferring exact hash match for historical versions)
     * or by uploaded file hash when unfiltered.
     */
    private BlockchainRecord resolveBlockchainRecord(
            Long contractId,
            boolean hasExplicitFilter,
            String uploadedHash
    ) {
        if (contractId != null) {
            BlockchainRecord exactMatch = blockchainRecordMapper.selectOne(
                    new LambdaQueryWrapper<BlockchainRecord>()
                            .eq(BlockchainRecord::getContractId, contractId)
                            .eq(BlockchainRecord::getFileHash, uploadedHash)
                            .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                            .orderByDesc(BlockchainRecord::getVersionNo)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (exactMatch != null) {
                return exactMatch;
            }
            return blockchainRecordMapper.selectOne(
                    new LambdaQueryWrapper<BlockchainRecord>()
                            .eq(BlockchainRecord::getContractId, contractId)
                            .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                            .orderByDesc(BlockchainRecord::getVersionNo)
                            .orderByDesc(BlockchainRecord::getAnchoredAt)
                            .orderByDesc(BlockchainRecord::getId)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
        }
        if (hasExplicitFilter) {
            return null;
        }
        return blockchainRecordMapper.selectOne(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getFileHash, uploadedHash)
                        .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                        .orderByDesc(BlockchainRecord::getAnchoredAt)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Query live blockchain gateway by exact evidenceId, template key, contractNo, or uploaded file hash.
     */
    private ChainEvidenceDTO resolveChainEvidence(
            LaborContract contract,
            BlockchainRecord dbRecord,
            String fallbackContractNo,
            String uploadedHash
    ) {
        if (dbRecord != null && ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE.equals(dbRecord.getBizType())) {
            String templateCode = extractTemplateCode(dbRecord.getBizCode());
            return chainGateway.queryTemplateEvidence(
                    dbRecord.getOrgId(),
                    templateCode,
                    dbRecord.getVersionNo()
            );
        }
        if (dbRecord != null && StringUtils.hasText(dbRecord.getEvidenceId())) {
            ChainEvidenceDTO byId = chainGateway.queryEvidenceById(dbRecord.getEvidenceId());
            if (byId != null && byId.isExists()) {
                return byId;
            }
        }
        if (contract != null) {
            return chainGateway.queryEvidenceByContractNo(contract.getContractNo());
        }
        if (fallbackContractNo != null) {
            return chainGateway.queryEvidenceByContractNo(fallbackContractNo);
        }
        return chainGateway.queryEvidenceByFileHash(uploadedHash);
    }

    /**
     * Determine whether verification targets a TEMPLATE or CONTRACT evidence record.
     */
    private String resolveVerifyTargetType(BlockchainRecord dbRecord, ChainEvidenceDTO chainEvidence) {
        if (dbRecord != null && ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE.equals(dbRecord.getBizType())) {
            return ContractWorkflowConstants.VERIFY_TARGET_TEMPLATE;
        }
        if (chainEvidence != null
                && chainEvidence.isExists()
                && ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE.equals(chainEvidence.getBizType())) {
            return ContractWorkflowConstants.VERIFY_TARGET_TEMPLATE;
        }
        return ContractWorkflowConstants.VERIFY_TARGET_CONTRACT;
    }

    /**
     * Extract templateCode portion from bizCode formatted as templateCode:versionNo.
     */
    private String extractTemplateCode(String bizCode) {
        if (!StringUtils.hasText(bizCode)) {
            return "";
        }
        int sepIndex = bizCode.lastIndexOf(':');
        if (sepIndex <= 0) {
            return bizCode;
        }
        return bizCode.substring(0, sepIndex);
    }

    /**
     * Perform null-safe case-insensitive string equality check.
     */
    private boolean equalsIgnoreCaseSafe(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return left.equalsIgnoreCase(right);
    }

    /**
     * Compare two optional metadata strings case-insensitively, treating null and blank as equivalent.
     */
    private boolean equalsOptionalIgnoreCase(String left, String right) {
        String normLeft = StringUtils.hasText(left) ? left.trim() : "";
        String normRight = StringUtils.hasText(right) ? right.trim() : "";
        return normLeft.equalsIgnoreCase(normRight);
    }

    /**
     * Resolved template metadata attached to contract anchoring requests.
     */
    private record TemplateAnchorMeta(String templateCode, int templateVersionNo, String templateHash) {
    }

    /**
     * Immutable verification evaluation result value object.
     */
    public record VerificationVerdict(String result, String expectedHash, String detail) {
    }
}
