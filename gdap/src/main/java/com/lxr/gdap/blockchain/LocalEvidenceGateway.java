package com.lxr.gdap.blockchain;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.mapper.BlockchainRecordMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Default local deterministic evidence gateway explicitly labeled with chainMode=LOCAL.
 * Enforces the same immutability, uniqueness, and prevEvidenceId chaining invariants as Solidity contracts
 * and warms up confirmed LOCAL records from PostgreSQL on startup.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "gdap.blockchain", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalEvidenceGateway implements EvidenceChainGateway, ApplicationRunner {

    public static final String CHAIN_MODE_LOCAL = ContractWorkflowConstants.CHAIN_MODE_LOCAL;

    private static final String LOCAL_CONTRACT_ADDRESS = "0x00000000000000000000000000000000000010ca";
    private static final long INITIAL_BLOCK_HEIGHT = 1000L;
    private static final String LOCAL_NETWORK_SUFFIX = "-LOCAL";
    private static final Pattern LOWER_HEX_SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    private final GdapProperties properties;
    private final ObjectProvider<BlockchainRecordMapper> blockchainRecordMapperProvider;
    private final Object ledgerLock = new Object();
    private final AtomicLong blockHeightCounter = new AtomicLong(INITIAL_BLOCK_HEIGHT);

    private final Map<String, ChainEvidenceDTO> templateByKey = new ConcurrentHashMap<>();
    private final Map<String, ChainEvidenceDTO> templateByEvidenceId = new ConcurrentHashMap<>();
    private final Map<String, ChainEvidenceDTO> templateByFileHash = new ConcurrentHashMap<>();

    private final Map<String, ChainEvidenceDTO> evidenceById = new ConcurrentHashMap<>();
    private final Map<String, List<String>> historyByContractNo = new ConcurrentHashMap<>();
    private final Map<String, String> latestEvidenceIdByContractNo = new ConcurrentHashMap<>();
    private final Map<String, String> evidenceIdByFileHash = new ConcurrentHashMap<>();

    /**
     * Initialize local evidence gateway without database warm-up (used by unit tests).
     */
    public LocalEvidenceGateway(GdapProperties properties) {
        this.properties = properties;
        this.blockchainRecordMapperProvider = null;
    }

    /**
     * Initialize local evidence gateway with optional database mapper for startup ledger warm-up.
     */
    @Autowired
    public LocalEvidenceGateway(
            GdapProperties properties,
            ObjectProvider<BlockchainRecordMapper> blockchainRecordMapperProvider
    ) {
        this.properties = properties;
        this.blockchainRecordMapperProvider = blockchainRecordMapperProvider;
    }

    /**
     * Warm up local simulated ledger from persisted CONFIRMED LOCAL blockchain_record rows after boot.
     */
    @Override
    public void run(ApplicationArguments args) {
        warmUpFromDatabase();
    }

    /**
     * Replay confirmed LOCAL blockchain_record rows into memory so restarts preserve local ledger state.
     */
    public int warmUpFromDatabase() {
        if (blockchainRecordMapperProvider == null) {
            return 0;
        }
        BlockchainRecordMapper mapper = blockchainRecordMapperProvider.getIfAvailable();
        if (mapper == null) {
            return 0;
        }

        try {
            List<BlockchainRecord> records = mapper.selectList(
                    new LambdaQueryWrapper<BlockchainRecord>()
                            .eq(BlockchainRecord::getChainMode, CHAIN_MODE_LOCAL)
                            .eq(BlockchainRecord::getChainStatus, ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                            .orderByAsc(BlockchainRecord::getBlockNumber)
                            .orderByAsc(BlockchainRecord::getId)
            );
            if (records == null || records.isEmpty()) {
                return 0;
            }

            int loaded = 0;

            // Rebuild template and contract hash-chain maps atomically in chronological block order
            synchronized (ledgerLock) {
                for (BlockchainRecord record : records) {
                    if (replayRecordLocked(record)) {
                        loaded += 1;
                    }
                    if (record.getBlockNumber() != null && record.getBlockNumber() > blockHeightCounter.get()) {
                        blockHeightCounter.set(record.getBlockNumber());
                    }
                }
            }
            log.info("LocalEvidenceGateway warmed up {} confirmed LOCAL evidence records from database", loaded);
            return loaded;
        } catch (Exception ex) {
            log.warn("LocalEvidenceGateway skipped database warm-up due to error: {}", ex.getMessage());
            return 0;
        }
    }

    /**
     * Anchor a published template version SHA-256 digest onto the immutable local ledger.
     */
    @Override
    public AnchorResult anchorTemplate(AnchorRequest request) {
        long startNanos = System.nanoTime();
        if (request == null || request.getOrgId() == null || request.getOrgId() <= 0L) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive orgId is required for template anchoring");
        }
        if (!StringUtils.hasText(request.getTemplateCode())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "templateCode is required for template anchoring");
        }
        int versionNo = request.getTemplateVersionNo() != null
                ? request.getTemplateVersionNo()
                : (request.getVersionNo() != null ? request.getVersionNo() : 0);
        if (versionNo <= 0) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive template versionNo is required");
        }

        String templateCode = request.getTemplateCode().trim();
        String fileHash = validateLowerHexSha256(request.getFileHash(), "fileHash");
        String templateKey = buildTemplateKey(request.getOrgId(), templateCode, versionNo);

        synchronized (ledgerLock) {
            // Enforce uniqueness across template key, evidenceId, and fileHash across both ledgers
            if (templateByKey.containsKey(templateKey)) {
                throw new BusinessException(
                        ResultCode.CONTRACT_IMMUTABLE,
                        "Template version already anchored on local ledger: " + templateKey
                );
            }
            ensureFileHashUnusedLocked(fileHash);

            long blockNumber = blockHeightCounter.incrementAndGet();
            String evidenceId = generateUniqueEvidenceIdLocked(CommonConstants.TEMPLATE_EVIDENCE_PREFIX);
            String txSeed = templateKey + "|" + fileHash + "|" + blockNumber + "|" + evidenceId;
            String txHash = CommonConstants.HEX_PREFIX_LOWER + Sha256Utils.sha256Hex(txSeed);
            String blockHash = CommonConstants.HEX_PREFIX_LOWER
                    + Sha256Utils.sha256Hex("BLOCK|" + blockNumber + "|" + txHash);
            LocalDateTime now = LocalDateTime.now();

            ChainEvidenceDTO stored = ChainEvidenceDTO.builder()
                    .exists(true)
                    .evidenceId(evidenceId)
                    .orgId(request.getOrgId())
                    .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                    .templateCode(templateCode)
                    .templateVersionNo(versionNo)
                    .fileHash(fileHash)
                    .versionNo(versionNo)
                    .signerSummary(request.getSignerSummary())
                    .txHash(txHash)
                    .blockNumber(blockNumber)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .anchoredAt(now)
                    .build();

            templateByKey.put(templateKey, stored);
            templateByEvidenceId.put(evidenceId, stored);
            templateByFileHash.put(fileHash, stored);

            long pureChainMs = Math.max(0L, (System.nanoTime() - startNanos) / CommonConstants.NANOS_PER_MILLI);
            String rawReceipt = "{\"mode\":\"LOCAL\",\"status\":\"0x0\",\"bizType\":\"TEMPLATE\",\"blockNumber\":"
                    + blockNumber + ",\"txHash\":\"" + txHash + "\"}";

            return buildAnchorResult(evidenceId, txHash, blockNumber, blockHash, pureChainMs, rawReceipt, now);
        }
    }

    /**
     * Query local immutable template ledger by organization ID, template code, and version number.
     */
    @Override
    public ChainEvidenceDTO queryTemplateEvidence(Long orgId, String templateCode, Integer versionNo) {
        if (orgId == null || !StringUtils.hasText(templateCode) || versionNo == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .orgId(orgId)
                    .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                    .templateCode(templateCode)
                    .templateVersionNo(versionNo)
                    .versionNo(versionNo)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        ChainEvidenceDTO dto = templateByKey.get(buildTemplateKey(orgId, templateCode.trim(), versionNo));
        if (dto == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .orgId(orgId)
                    .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                    .templateCode(templateCode.trim())
                    .templateVersionNo(versionNo)
                    .versionNo(versionNo)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        return dto;
    }

    /**
     * Anchor a contract, amendment, or renewal hash into the append-only local ledger.
     */
    @Override
    public AnchorResult anchorEvidence(AnchorRequest request) {
        long startNanos = System.nanoTime();
        if (request == null || !StringUtils.hasText(request.getContractNo())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "contractNo is required for contract anchoring");
        }

        String contractNo = request.getContractNo().trim();
        String fileHash = validateLowerHexSha256(request.getFileHash(), "fileHash");
        String templateHash = StringUtils.hasText(request.getTemplateHash())
                ? validateLowerHexSha256(request.getTemplateHash(), "templateHash")
                : null;
        String recordType = StringUtils.hasText(request.getRecordType())
                ? request.getRecordType().trim()
                : ContractWorkflowConstants.VERSION_TYPE_ORIGINAL;
        String prevEvidenceId = StringUtils.hasText(request.getPrevEvidenceId())
                ? request.getPrevEvidenceId().trim()
                : null;

        synchronized (ledgerLock) {
            // Enforce identical fileHash uniqueness and prevEvidenceId hash-chain rules as Solidity
            ensureFileHashUnusedLocked(fileHash);
            validateRecordChainLocked(contractNo, recordType, prevEvidenceId);

            long blockNumber = blockHeightCounter.incrementAndGet();
            String evidenceId = generateUniqueEvidenceIdLocked(CommonConstants.EVIDENCE_ID_PREFIX);
            String txSeed = contractNo + "|" + fileHash + "|" + blockNumber + "|" + evidenceId;
            String txHash = CommonConstants.HEX_PREFIX_LOWER + Sha256Utils.sha256Hex(txSeed);
            String blockHash = CommonConstants.HEX_PREFIX_LOWER
                    + Sha256Utils.sha256Hex("BLOCK|" + blockNumber + "|" + txHash);
            LocalDateTime now = LocalDateTime.now();

            String bizType = resolveContractBizType(request.getBizType(), recordType);
            ChainEvidenceDTO stored = ChainEvidenceDTO.builder()
                    .exists(true)
                    .evidenceId(evidenceId)
                    .orgId(request.getOrgId())
                    .bizType(bizType)
                    .contractNo(contractNo)
                    .templateCode(request.getTemplateCode())
                    .templateVersionNo(request.getTemplateVersionNo())
                    .templateHash(templateHash)
                    .recordType(recordType)
                    .prevEvidenceId(prevEvidenceId)
                    .fileHash(fileHash)
                    .versionNo(request.getVersionNo())
                    .signerSummary(request.getSignerSummary())
                    .txHash(txHash)
                    .blockNumber(blockNumber)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .anchoredAt(now)
                    .build();

            evidenceById.put(evidenceId, stored);
            historyByContractNo.computeIfAbsent(contractNo, key -> new ArrayList<>()).add(evidenceId);
            latestEvidenceIdByContractNo.put(contractNo, evidenceId);
            evidenceIdByFileHash.put(fileHash, evidenceId);

            long pureChainMs = Math.max(0L, (System.nanoTime() - startNanos) / CommonConstants.NANOS_PER_MILLI);
            String rawReceipt = "{\"mode\":\"LOCAL\",\"status\":\"0x0\",\"recordType\":\"" + recordType
                    + "\",\"blockNumber\":" + blockNumber + ",\"txHash\":\"" + txHash + "\"}";

            return buildAnchorResult(evidenceId, txHash, blockNumber, blockHash, pureChainMs, rawReceipt, now);
        }
    }

    /**
     * Query local immutable ledger by globally unique evidence ID.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceById(String evidenceId) {
        if (!StringUtils.hasText(evidenceId)) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        ChainEvidenceDTO contractDto = evidenceById.get(evidenceId);
        if (contractDto != null) {
            return contractDto;
        }
        ChainEvidenceDTO templateDto = templateByEvidenceId.get(evidenceId);
        if (templateDto != null) {
            return templateDto;
        }
        return ChainEvidenceDTO.builder()
                .exists(false)
                .evidenceId(evidenceId)
                .chainMode(CHAIN_MODE_LOCAL)
                .build();
    }

    /**
     * Query latest local immutable ledger record by business contract number.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceByContractNo(String contractNo) {
        if (!StringUtils.hasText(contractNo)) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .contractNo(contractNo)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        String latestId = latestEvidenceIdByContractNo.get(contractNo);
        if (latestId == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .contractNo(contractNo)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        ChainEvidenceDTO dto = evidenceById.get(latestId);
        if (dto == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .contractNo(contractNo)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        return dto;
    }

    /**
     * Query full append-only evidence history for a contract number ordered chronologically.
     */
    @Override
    public List<ChainEvidenceDTO> queryContractHistory(String contractNo) {
        if (!StringUtils.hasText(contractNo)) {
            return Collections.emptyList();
        }
        synchronized (ledgerLock) {
            List<String> ids = historyByContractNo.get(contractNo);
            if (ids == null || ids.isEmpty()) {
                return Collections.emptyList();
            }
            List<ChainEvidenceDTO> history = new ArrayList<>(ids.size());
            for (String evidenceId : ids) {
                ChainEvidenceDTO record = evidenceById.get(evidenceId);
                if (record != null) {
                    history.add(record);
                }
            }
            return history;
        }
    }

    /**
     * Query local immutable contract ledger by SHA-256 file hash.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceByFileHash(String fileHash) {
        if (!StringUtils.hasText(fileHash)) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .fileHash(fileHash)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        String evidenceId = evidenceIdByFileHash.get(fileHash);
        if (evidenceId == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .fileHash(fileHash)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        ChainEvidenceDTO dto = evidenceById.get(evidenceId);
        if (dto == null) {
            return ChainEvidenceDTO.builder()
                    .exists(false)
                    .fileHash(fileHash)
                    .chainMode(CHAIN_MODE_LOCAL)
                    .build();
        }
        return dto;
    }

    /**
     * Return LOCAL chain mode label.
     */
    @Override
    public String getChainMode() {
        return CHAIN_MODE_LOCAL;
    }

    /**
     * Replay a single confirmed LOCAL database record into memory while holding ledgerLock.
     */
    private boolean replayRecordLocked(BlockchainRecord record) {
        if (record == null || !StringUtils.hasText(record.getEvidenceId()) || !StringUtils.hasText(record.getFileHash())) {
            return false;
        }
        if (ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE.equals(record.getBizType())) {
            return replayTemplateRecordLocked(record);
        }
        return replayContractRecordLocked(record);
    }

    /**
     * Replay a confirmed TEMPLATE blockchain_record row into template lookup maps.
     */
    private boolean replayTemplateRecordLocked(BlockchainRecord record) {
        if (record.getOrgId() == null || !StringUtils.hasText(record.getBizCode())) {
            return false;
        }
        String templateCode = extractTemplateCode(record.getBizCode());
        int versionNo = record.getVersionNo() != null ? record.getVersionNo() : CommonConstants.INITIAL_VERSION_NO;
        String templateKey = buildTemplateKey(record.getOrgId(), templateCode, versionNo);
        if (templateByKey.containsKey(templateKey) || templateByEvidenceId.containsKey(record.getEvidenceId())) {
            return false;
        }

        ChainEvidenceDTO dto = ChainEvidenceDTO.builder()
                .exists(true)
                .evidenceId(record.getEvidenceId())
                .orgId(record.getOrgId())
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                .templateCode(templateCode)
                .templateVersionNo(versionNo)
                .fileHash(record.getFileHash())
                .versionNo(versionNo)
                .txHash(record.getTxHash())
                .blockNumber(record.getBlockNumber())
                .chainMode(CHAIN_MODE_LOCAL)
                .anchoredAt(record.getAnchoredAt())
                .build();

        templateByKey.put(templateKey, dto);
        templateByEvidenceId.put(record.getEvidenceId(), dto);
        templateByFileHash.put(record.getFileHash(), dto);
        return true;
    }

    /**
     * Replay a confirmed CONTRACT or AMENDMENT blockchain_record row into contract history maps.
     */
    private boolean replayContractRecordLocked(BlockchainRecord record) {
        if (!StringUtils.hasText(record.getBizCode()) || evidenceById.containsKey(record.getEvidenceId())) {
            return false;
        }

        String recordType = inferRecordType(record);
        ChainEvidenceDTO dto = ChainEvidenceDTO.builder()
                .exists(true)
                .evidenceId(record.getEvidenceId())
                .orgId(record.getOrgId())
                .bizType(record.getBizType())
                .contractNo(record.getBizCode())
                .templateHash(record.getTemplateHash())
                .recordType(recordType)
                .prevEvidenceId(record.getPrevEvidenceId())
                .fileHash(record.getFileHash())
                .versionNo(record.getVersionNo())
                .txHash(record.getTxHash())
                .blockNumber(record.getBlockNumber())
                .chainMode(CHAIN_MODE_LOCAL)
                .anchoredAt(record.getAnchoredAt())
                .build();

        evidenceById.put(record.getEvidenceId(), dto);
        historyByContractNo.computeIfAbsent(record.getBizCode(), key -> new ArrayList<>()).add(record.getEvidenceId());
        latestEvidenceIdByContractNo.put(record.getBizCode(), record.getEvidenceId());
        evidenceIdByFileHash.put(record.getFileHash(), record.getEvidenceId());
        return true;
    }

    /**
     * Enforce recordType and prevEvidenceId linkage invariants while holding ledgerLock.
     */
    private void validateRecordChainLocked(String contractNo, String recordType, String prevEvidenceId) {
        List<String> history = historyByContractNo.get(contractNo);
        int historySize = history == null ? 0 : history.size();

        if (ContractWorkflowConstants.VERSION_TYPE_ORIGINAL.equals(recordType)) {
            if (historySize > 0) {
                throw new BusinessException(
                        ResultCode.CONTRACT_IMMUTABLE,
                        "Original contract already anchored on local ledger: " + contractNo
                );
            }
            if (StringUtils.hasText(prevEvidenceId)) {
                throw new BusinessException(
                        ResultCode.CONTRACT_IMMUTABLE,
                        "Original contract prevEvidenceId must be empty"
                );
            }
            return;
        }

        boolean validFollowUp = ContractWorkflowConstants.VERSION_TYPE_AMENDMENT.equals(recordType)
                || ContractWorkflowConstants.VERSION_TYPE_RENEWAL.equals(recordType);
        if (!validFollowUp) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid evidence recordType: " + recordType);
        }
        if (historySize == 0) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Base evidence missing for amendment/renewal: " + contractNo
            );
        }
        if (!StringUtils.hasText(prevEvidenceId)) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "prevEvidenceId is required for amendment/renewal anchoring"
            );
        }
        String latestId = latestEvidenceIdByContractNo.get(contractNo);
        if (!prevEvidenceId.equals(latestId)) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "prevEvidenceId does not match latest anchored evidence: " + latestId
            );
        }
    }

    /**
     * Ensure fileHash is unused in both contract and template local ledgers.
     */
    private void ensureFileHashUnusedLocked(String fileHash) {
        if (evidenceIdByFileHash.containsKey(fileHash) || templateByFileHash.containsKey(fileHash)) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "File hash already anchored on local ledger: " + fileHash
            );
        }
    }

    /**
     * Validate lowercase 64-character SHA-256 hexadecimal digest.
     */
    private String validateLowerHexSha256(String value, String fieldName) {
        if (!StringUtils.hasText(value) || !LOWER_HEX_SHA256.matcher(value).matches()) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    fieldName + " must be a 64-character lowercase SHA-256 hex digest"
            );
        }
        return value;
    }

    /**
     * Resolve persisted bizType label for a contract/amendment/renewal request.
     */
    private String resolveContractBizType(String requestedBizType, String recordType) {
        if (StringUtils.hasText(requestedBizType)) {
            return requestedBizType.trim();
        }
        if (ContractWorkflowConstants.VERSION_TYPE_AMENDMENT.equals(recordType)) {
            return ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT;
        }
        return ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT;
    }

    /**
     * Infer recordType during warm-up from persisted rawReceipt, bizType, and prevEvidenceId.
     */
    private String inferRecordType(BlockchainRecord record) {
        if (StringUtils.hasText(record.getRawReceipt()) && record.getRawReceipt().contains("\"recordType\":\"RENEWAL\"")) {
            return ContractWorkflowConstants.VERSION_TYPE_RENEWAL;
        }
        if (ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT.equals(record.getBizType())) {
            return ContractWorkflowConstants.VERSION_TYPE_AMENDMENT;
        }
        if (StringUtils.hasText(record.getPrevEvidenceId())) {
            return ContractWorkflowConstants.VERSION_TYPE_RENEWAL;
        }
        return ContractWorkflowConstants.VERSION_TYPE_ORIGINAL;
    }

    /**
     * Extract templateCode portion from bizCode formatted as templateCode:versionNo.
     */
    private String extractTemplateCode(String bizCode) {
        int sepIndex = bizCode.lastIndexOf(':');
        if (sepIndex <= 0) {
            return bizCode;
        }
        return bizCode.substring(0, sepIndex);
    }

    /**
     * Build composite template lookup key matching Solidity keccak256 inputs.
     */
    private String buildTemplateKey(Long orgId, String templateCode, int versionNo) {
        return orgId + "|" + templateCode + "|" + versionNo;
    }

    /**
     * Construct a normalized LOCAL AnchorResult receipt DTO.
     */
    private AnchorResult buildAnchorResult(
            String evidenceId,
            String txHash,
            long blockNumber,
            String blockHash,
            long pureChainMs,
            String rawReceipt,
            LocalDateTime now
    ) {
        return AnchorResult.builder()
                .evidenceId(evidenceId)
                .txHash(txHash)
                .blockNumber(blockNumber)
                .blockHash(blockHash)
                .contractAddress(LOCAL_CONTRACT_ADDRESS)
                .chainMode(CHAIN_MODE_LOCAL)
                .networkName(properties.getBlockchain().getNetworkName() + LOCAL_NETWORK_SUFFIX)
                .groupId(properties.getBlockchain().getGroupId())
                .chainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                .pureChainMs(pureChainMs)
                .rawReceipt(rawReceipt)
                .anchoredAt(now)
                .build();
    }

    /**
     * Generate a globally unique prefixed evidence identifier within the local ledger.
     */
    private String generateUniqueEvidenceIdLocked(String prefix) {
        String candidate;
        do {
            candidate = prefix + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_EVIDENCE)
                    .toUpperCase();
        } while (evidenceById.containsKey(candidate) || templateByEvidenceId.containsKey(candidate));
        return candidate;
    }
}
