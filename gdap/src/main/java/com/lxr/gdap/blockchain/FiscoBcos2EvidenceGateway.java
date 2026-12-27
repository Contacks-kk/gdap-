package com.lxr.gdap.blockchain;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.fisco.bcos.sdk.BcosSDK;
import org.fisco.bcos.sdk.client.Client;
import org.fisco.bcos.sdk.config.ConfigOption;
import org.fisco.bcos.sdk.config.model.ConfigProperty;
import org.fisco.bcos.sdk.crypto.keypair.CryptoKeyPair;
import org.fisco.bcos.sdk.model.CryptoType;
import org.fisco.bcos.sdk.model.TransactionReceipt;
import org.fisco.bcos.sdk.transaction.manager.AssembleTransactionProcessor;
import org.fisco.bcos.sdk.transaction.manager.TransactionProcessorFactory;
import org.fisco.bcos.sdk.transaction.model.dto.CallResponse;
import org.fisco.bcos.sdk.transaction.model.dto.TransactionResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.lang.reflect.Array;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * FISCO BCOS 2.x blockchain gateway assembled conditionally when gdap.blockchain.mode=fisco.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "gdap.blockchain", name = "mode", havingValue = "fisco")
public class FiscoBcos2EvidenceGateway implements EvidenceChainGateway {

    public static final String CHAIN_MODE_FISCO = ContractWorkflowConstants.CHAIN_MODE_FISCO;

    private static final String ABI_METHOD_ANCHOR_TEMPLATE = "anchorTemplate";
    private static final String ABI_METHOD_GET_TEMPLATE_EVIDENCE = "getTemplateEvidence";
    private static final String ABI_METHOD_ANCHOR_EVIDENCE = "anchorEvidence";
    private static final String ABI_METHOD_GET_EVIDENCE_BY_ID = "getEvidenceById";
    private static final String ABI_METHOD_GET_EVIDENCE = "getEvidence";
    private static final String ABI_METHOD_GET_HISTORY = "getContractEvidenceHistory";
    private static final String ABI_METHOD_GET_BY_FILE_HASH = "getEvidenceByFileHash";

    private static final int TEMPLATE_FIELD_COUNT = 9;
    private static final int TPL_IDX_EVIDENCE_ID = 0;
    private static final int TPL_IDX_ORG_ID = 1;
    private static final int TPL_IDX_CODE = 2;
    private static final int TPL_IDX_VERSION_NO = 3;
    private static final int TPL_IDX_FILE_HASH = 4;
    private static final int TPL_IDX_SIGNER_SUMMARY = 5;
    private static final int TPL_IDX_TIMESTAMP = 6;
    private static final int TPL_IDX_EXISTS = 8;

    private static final int EVIDENCE_FIELD_COUNT = 14;
    private static final int EVD_IDX_ID = 0;
    private static final int EVD_IDX_ORG_ID = 1;
    private static final int EVD_IDX_CONTRACT_NO = 2;
    private static final int EVD_IDX_TEMPLATE_CODE = 3;
    private static final int EVD_IDX_TEMPLATE_VERSION_NO = 4;
    private static final int EVD_IDX_TEMPLATE_HASH = 5;
    private static final int EVD_IDX_FILE_HASH = 6;
    private static final int EVD_IDX_VERSION_NO = 7;
    private static final int EVD_IDX_RECORD_TYPE = 8;
    private static final int EVD_IDX_PREV_EVIDENCE_ID = 9;
    private static final int EVD_IDX_SIGNER_SUMMARY = 10;
    private static final int EVD_IDX_TIMESTAMP = 11;
    private static final int EVD_IDX_EXISTS = 13;

    private static final int CONFIG_MAP_CAPACITY = 4;
    private static final String PEM_ACCOUNT_TYPE = "pem";

    private static final String TEMPLATE_RECORD_COMPONENTS = """
            [
              {"internalType": "string", "name": "evidenceId", "type": "string"},
              {"internalType": "uint256", "name": "orgId", "type": "uint256"},
              {"internalType": "string", "name": "templateCode", "type": "string"},
              {"internalType": "uint256", "name": "versionNo", "type": "uint256"},
              {"internalType": "string", "name": "fileHash", "type": "string"},
              {"internalType": "string", "name": "signerSummary", "type": "string"},
              {"internalType": "uint256", "name": "anchoredTimestamp", "type": "uint256"},
              {"internalType": "address", "name": "submitter", "type": "address"},
              {"internalType": "bool", "name": "exists", "type": "bool"}
            ]
            """;

    private static final String EVIDENCE_INPUT_COMPONENTS = """
            [
              {"internalType": "string", "name": "evidenceId", "type": "string"},
              {"internalType": "uint256", "name": "orgId", "type": "uint256"},
              {"internalType": "string", "name": "contractNo", "type": "string"},
              {"internalType": "string", "name": "templateCode", "type": "string"},
              {"internalType": "uint256", "name": "templateVersionNo", "type": "uint256"},
              {"internalType": "string", "name": "templateHash", "type": "string"},
              {"internalType": "string", "name": "fileHash", "type": "string"},
              {"internalType": "uint256", "name": "versionNo", "type": "uint256"},
              {"internalType": "string", "name": "recordType", "type": "string"},
              {"internalType": "string", "name": "prevEvidenceId", "type": "string"},
              {"internalType": "string", "name": "signerSummary", "type": "string"}
            ]
            """;

    private static final String EVIDENCE_RECORD_COMPONENTS = """
            [
              {"internalType": "string", "name": "evidenceId", "type": "string"},
              {"internalType": "uint256", "name": "orgId", "type": "uint256"},
              {"internalType": "string", "name": "contractNo", "type": "string"},
              {"internalType": "string", "name": "templateCode", "type": "string"},
              {"internalType": "uint256", "name": "templateVersionNo", "type": "uint256"},
              {"internalType": "string", "name": "templateHash", "type": "string"},
              {"internalType": "string", "name": "fileHash", "type": "string"},
              {"internalType": "uint256", "name": "versionNo", "type": "uint256"},
              {"internalType": "string", "name": "recordType", "type": "string"},
              {"internalType": "string", "name": "prevEvidenceId", "type": "string"},
              {"internalType": "string", "name": "signerSummary", "type": "string"},
              {"internalType": "uint256", "name": "anchoredTimestamp", "type": "uint256"},
              {"internalType": "address", "name": "submitter", "type": "address"},
              {"internalType": "bool", "name": "exists", "type": "bool"}
            ]
            """;

    private static final String CONTRACT_EVIDENCE_SERVICE_ABI = """
            [
              {
                "inputs": [
                  {"internalType": "string", "name": "evidenceId", "type": "string"},
                  {"internalType": "uint256", "name": "orgId", "type": "uint256"},
                  {"internalType": "string", "name": "templateCode", "type": "string"},
                  {"internalType": "uint256", "name": "versionNo", "type": "uint256"},
                  {"internalType": "string", "name": "fileHash", "type": "string"},
                  {"internalType": "string", "name": "signerSummary", "type": "string"}
                ],
                "name": "anchorTemplate",
                "outputs": [{"internalType": "bool", "name": "", "type": "bool"}],
                "stateMutability": "nonpayable",
                "type": "function"
              },
              {
                "inputs": [
                  {"internalType": "uint256", "name": "orgId", "type": "uint256"},
                  {"internalType": "string", "name": "templateCode", "type": "string"},
                  {"internalType": "uint256", "name": "versionNo", "type": "uint256"}
                ],
                "name": "getTemplateEvidence",
                "outputs": [
                  {
                    "components": %s,
                    "internalType": "struct ContractEvidenceStorage.TemplateEvidenceRecord",
                    "name": "",
                    "type": "tuple"
                  }
                ],
                "stateMutability": "view",
                "type": "function"
              },
              {
                "inputs": [
                  {
                    "components": %s,
                    "internalType": "struct ContractEvidenceStorage.ContractEvidenceInput",
                    "name": "input",
                    "type": "tuple"
                  }
                ],
                "name": "anchorEvidence",
                "outputs": [{"internalType": "bool", "name": "", "type": "bool"}],
                "stateMutability": "nonpayable",
                "type": "function"
              },
              {
                "inputs": [{"internalType": "string", "name": "evidenceId", "type": "string"}],
                "name": "getEvidenceById",
                "outputs": [
                  {
                    "components": %s,
                    "internalType": "struct ContractEvidenceStorage.ContractEvidenceRecord",
                    "name": "",
                    "type": "tuple"
                  }
                ],
                "stateMutability": "view",
                "type": "function"
              },
              {
                "inputs": [{"internalType": "string", "name": "contractNo", "type": "string"}],
                "name": "getEvidence",
                "outputs": [
                  {
                    "components": %s,
                    "internalType": "struct ContractEvidenceStorage.ContractEvidenceRecord",
                    "name": "",
                    "type": "tuple"
                  }
                ],
                "stateMutability": "view",
                "type": "function"
              },
              {
                "inputs": [{"internalType": "string", "name": "contractNo", "type": "string"}],
                "name": "getContractEvidenceHistory",
                "outputs": [{"internalType": "string[]", "name": "", "type": "string[]"}],
                "stateMutability": "view",
                "type": "function"
              },
              {
                "inputs": [{"internalType": "string", "name": "fileHash", "type": "string"}],
                "name": "getEvidenceByFileHash",
                "outputs": [
                  {
                    "components": %s,
                    "internalType": "struct ContractEvidenceStorage.ContractEvidenceRecord",
                    "name": "",
                    "type": "tuple"
                  }
                ],
                "stateMutability": "view",
                "type": "function"
              }
            ]
            """.formatted(
            TEMPLATE_RECORD_COMPONENTS,
            EVIDENCE_INPUT_COMPONENTS,
            EVIDENCE_RECORD_COMPONENTS,
            EVIDENCE_RECORD_COMPONENTS,
            EVIDENCE_RECORD_COMPONENTS
    );

    private final GdapProperties properties;
    private final Object sdkInitLock = new Object();
    private volatile BcosSDK bcosSdk;
    private volatile AssembleTransactionProcessor txProcessor;
    private volatile CryptoKeyPair cryptoKeyPair;

    /**
     * Construct FISCO BCOS 2.x gateway using externalized blockchain properties.
     */
    public FiscoBcos2EvidenceGateway(GdapProperties properties) {
        this.properties = properties;
    }

    /**
     * Anchor a published template version SHA-256 digest onto FISCO BCOS.
     */
    @Override
    public AnchorResult anchorTemplate(AnchorRequest request) {
        ensureConnected();
        String contractAddress = requireContractAddress();
        validatePositiveOrgId(request.getOrgId());

        int versionNo = request.getTemplateVersionNo() != null
                ? request.getTemplateVersionNo()
                : (request.getVersionNo() != null ? request.getVersionNo() : CommonConstants.INITIAL_VERSION_NO);
        String evidenceId = generateEvidenceId(CommonConstants.TEMPLATE_EVIDENCE_PREFIX);
        List<Object> params = List.of(
                evidenceId,
                BigInteger.valueOf(request.getOrgId()),
                nullToEmpty(request.getTemplateCode()),
                BigInteger.valueOf(versionNo),
                nullToEmpty(request.getFileHash()),
                nullToEmpty(request.getSignerSummary())
        );

        // Execute anchorTemplate transaction and measure pure chain latency
        return sendAnchorTransaction(
                contractAddress,
                ABI_METHOD_ANCHOR_TEMPLATE,
                params,
                evidenceId,
                request.getTemplateCode()
        );
    }

    /**
     * Query on-chain template version evidence by organization ID, template code, and version number.
     */
    @Override
    public ChainEvidenceDTO queryTemplateEvidence(Long orgId, String templateCode, Integer versionNo) {
        ensureConnected();
        String contractAddress = requireContractAddress();
        if (orgId == null || orgId <= 0L || !StringUtils.hasText(templateCode) || versionNo == null || versionNo <= 0) {
            return buildNotFoundTemplateEvidence(orgId, templateCode, versionNo);
        }

        // Invoke view method getTemplateEvidence and unpack returned struct tuple
        try {
            CallResponse response = txProcessor.sendCall(
                    cryptoKeyPair.getAddress(),
                    contractAddress,
                    CONTRACT_EVIDENCE_SERVICE_ABI,
                    ABI_METHOD_GET_TEMPLATE_EVIDENCE,
                    List.of(BigInteger.valueOf(orgId), templateCode, BigInteger.valueOf(versionNo))
            );
            List<Object> fields = unwrapTupleFields(response.getReturnObject(), TEMPLATE_FIELD_COUNT);
            if (fields == null || fields.size() < TEMPLATE_FIELD_COUNT) {
                return buildNotFoundTemplateEvidence(orgId, templateCode, versionNo);
            }

            boolean exists = Boolean.TRUE.equals(fields.get(TPL_IDX_EXISTS));
            if (!exists) {
                return buildNotFoundTemplateEvidence(orgId, templateCode, versionNo);
            }

            return ChainEvidenceDTO.builder()
                    .exists(true)
                    .evidenceId(asString(fields.get(TPL_IDX_EVIDENCE_ID)))
                    .orgId(asLong(fields.get(TPL_IDX_ORG_ID)))
                    .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                    .templateCode(asString(fields.get(TPL_IDX_CODE)))
                    .templateVersionNo(asInt(fields.get(TPL_IDX_VERSION_NO), versionNo))
                    .fileHash(asString(fields.get(TPL_IDX_FILE_HASH)))
                    .versionNo(asInt(fields.get(TPL_IDX_VERSION_NO), versionNo))
                    .signerSummary(asString(fields.get(TPL_IDX_SIGNER_SUMMARY)))
                    .chainMode(CHAIN_MODE_FISCO)
                    .anchoredAt(toLocalDateTime(fields.get(TPL_IDX_TIMESTAMP)))
                    .build();
        } catch (Exception ex) {
            log.error(
                    "FISCO BCOS queryTemplateEvidence error [orgId={}, templateCode={}, versionNo={}]",
                    orgId,
                    templateCode,
                    versionNo,
                    ex
            );
            throw new BusinessException(ResultCode.CHAIN_ERROR, "FISCO BCOS template query failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Send an anchorEvidence transaction with append-only metadata to FISCO BCOS ContractEvidenceService.
     */
    @Override
    public AnchorResult anchorEvidence(AnchorRequest request) {
        ensureConnected();
        String contractAddress = requireContractAddress();
        validatePositiveOrgId(request.getOrgId());

        String evidenceId = generateEvidenceId(CommonConstants.EVIDENCE_ID_PREFIX);
        String recordType = StringUtils.hasText(request.getRecordType())
                ? request.getRecordType().trim()
                : ContractWorkflowConstants.VERSION_TYPE_ORIGINAL;
        int templateVersionNo = request.getTemplateVersionNo() != null ? request.getTemplateVersionNo() : 0;
        int versionNo = request.getVersionNo() != null ? request.getVersionNo() : CommonConstants.INITIAL_VERSION_NO;

        // Pack ContractEvidenceInput struct fields in exact Solidity declaration order
        List<Object> inputTuple = List.of(
                evidenceId,
                BigInteger.valueOf(request.getOrgId()),
                nullToEmpty(request.getContractNo()),
                nullToEmpty(request.getTemplateCode()),
                BigInteger.valueOf(templateVersionNo),
                nullToEmpty(request.getTemplateHash()),
                nullToEmpty(request.getFileHash()),
                BigInteger.valueOf(versionNo),
                recordType,
                nullToEmpty(request.getPrevEvidenceId()),
                nullToEmpty(request.getSignerSummary())
        );

        return sendAnchorTransaction(
                contractAddress,
                ABI_METHOD_ANCHOR_EVIDENCE,
                List.of(inputTuple),
                evidenceId,
                request.getContractNo()
        );
    }

    /**
     * Query on-chain contract evidence record by globally unique evidence ID.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceById(String evidenceId) {
        if (!StringUtils.hasText(evidenceId)) {
            return buildNotFoundEvidence(null, null, null);
        }
        return queryContractEvidenceSingle(
                ABI_METHOD_GET_EVIDENCE_BY_ID,
                List.of(evidenceId),
                evidenceId,
                null,
                null
        );
    }

    /**
     * Query latest on-chain evidence record by contract number via read-only EVM call.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceByContractNo(String contractNo) {
        if (!StringUtils.hasText(contractNo)) {
            return buildNotFoundEvidence(null, null, null);
        }
        return queryContractEvidenceSingle(
                ABI_METHOD_GET_EVIDENCE,
                List.of(contractNo),
                null,
                contractNo,
                null
        );
    }

    /**
     * Query full append-only evidence history for a contract number ordered chronologically.
     */
    @Override
    public List<ChainEvidenceDTO> queryContractHistory(String contractNo) {
        ensureConnected();
        String contractAddress = requireContractAddress();
        if (!StringUtils.hasText(contractNo)) {
            return Collections.emptyList();
        }

        // Fetch ordered evidence ID list first, then resolve each immutable evidence record
        try {
            CallResponse response = txProcessor.sendCall(
                    cryptoKeyPair.getAddress(),
                    contractAddress,
                    CONTRACT_EVIDENCE_SERVICE_ABI,
                    ABI_METHOD_GET_HISTORY,
                    List.of(contractNo)
            );
            List<String> evidenceIds = extractStringList(response.getReturnObject());
            if (evidenceIds.isEmpty()) {
                return Collections.emptyList();
            }

            List<ChainEvidenceDTO> history = new ArrayList<>(evidenceIds.size());
            for (String evidenceId : evidenceIds) {
                ChainEvidenceDTO record = queryEvidenceById(evidenceId);
                if (record.isExists()) {
                    history.add(record);
                }
            }
            return history;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("FISCO BCOS queryContractHistory error [contractNo={}]", contractNo, ex);
            throw new BusinessException(ResultCode.CHAIN_ERROR, "FISCO BCOS history query failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Query on-chain contract evidence record directly by lowercase SHA-256 file hash.
     */
    @Override
    public ChainEvidenceDTO queryEvidenceByFileHash(String fileHash) {
        if (!StringUtils.hasText(fileHash)) {
            return buildNotFoundEvidence(null, null, null);
        }
        return queryContractEvidenceSingle(
                ABI_METHOD_GET_BY_FILE_HASH,
                List.of(fileHash),
                null,
                null,
                fileHash
        );
    }

    /**
     * Return FISCO chain mode label.
     */
    @Override
    public String getChainMode() {
        return CHAIN_MODE_FISCO;
    }

    /**
     * Execute a write transaction against ContractEvidenceService and construct normalized AnchorResult.
     */
    private AnchorResult sendAnchorTransaction(
            String contractAddress,
            String methodName,
            List<Object> params,
            String evidenceId,
            String bizCode
    ) {
        long startNanos = System.nanoTime();
        try {
            TransactionResponse response = txProcessor.sendTransactionAndGetResponse(
                    contractAddress,
                    CONTRACT_EVIDENCE_SERVICE_ABI,
                    methodName,
                    params
            );
            long pureChainMs = Math.max(0L, (System.nanoTime() - startNanos) / CommonConstants.NANOS_PER_MILLI);

            TransactionReceipt receipt = response.getTransactionReceipt();
            if (receipt == null
                    || !CommonConstants.FISCO_RECEIPT_SUCCESS_STATUS.equalsIgnoreCase(receipt.getStatus())) {
                String reason = response.getReceiptMessages() != null
                        ? response.getReceiptMessages()
                        : "Non-zero FISCO transaction receipt status";
                throw new BusinessException(ResultCode.CHAIN_ERROR, "FISCO anchor failed: " + reason);
            }

            long blockNumber = parseHexOrDecimalBlock(receipt.getBlockNumber());
            return AnchorResult.builder()
                    .evidenceId(evidenceId)
                    .txHash(receipt.getTransactionHash())
                    .blockNumber(blockNumber)
                    .blockHash(receipt.getBlockHash())
                    .contractAddress(contractAddress)
                    .chainMode(CHAIN_MODE_FISCO)
                    .networkName(properties.getBlockchain().getNetworkName())
                    .groupId(properties.getBlockchain().getGroupId())
                    .chainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED)
                    .pureChainMs(pureChainMs)
                    .rawReceipt(receipt.toString())
                    .anchoredAt(LocalDateTime.now())
                    .build();
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("FISCO BCOS {} invocation error [bizCode={}]", methodName, bizCode, ex);
            throw new BusinessException(
                    ResultCode.CHAIN_ERROR,
                    "FISCO BCOS anchor invocation failed: " + ex.getMessage(),
                    ex
            );
        }
    }

    /**
     * Invoke a read-only contract method returning ContractEvidenceRecord tuple.
     */
    private ChainEvidenceDTO queryContractEvidenceSingle(
            String methodName,
            List<Object> params,
            String fallbackEvidenceId,
            String fallbackContractNo,
            String fallbackFileHash
    ) {
        ensureConnected();
        String contractAddress = requireContractAddress();

        try {
            CallResponse response = txProcessor.sendCall(
                    cryptoKeyPair.getAddress(),
                    contractAddress,
                    CONTRACT_EVIDENCE_SERVICE_ABI,
                    methodName,
                    params
            );
            List<Object> fields = unwrapTupleFields(response.getReturnObject(), EVIDENCE_FIELD_COUNT);
            if (fields == null || fields.size() < EVIDENCE_FIELD_COUNT) {
                return buildNotFoundEvidence(fallbackEvidenceId, fallbackContractNo, fallbackFileHash);
            }

            boolean exists = Boolean.TRUE.equals(fields.get(EVD_IDX_EXISTS));
            if (!exists) {
                return buildNotFoundEvidence(fallbackEvidenceId, fallbackContractNo, fallbackFileHash);
            }

            String recordType = asString(fields.get(EVD_IDX_RECORD_TYPE));
            String bizType = ContractWorkflowConstants.VERSION_TYPE_AMENDMENT.equals(recordType)
                    ? ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT
                    : ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT;

            return ChainEvidenceDTO.builder()
                    .exists(true)
                    .evidenceId(asString(fields.get(EVD_IDX_ID)))
                    .orgId(asLong(fields.get(EVD_IDX_ORG_ID)))
                    .bizType(bizType)
                    .contractNo(asString(fields.get(EVD_IDX_CONTRACT_NO)))
                    .templateCode(emptyToNull(asString(fields.get(EVD_IDX_TEMPLATE_CODE))))
                    .templateVersionNo(asNullablePositiveInt(fields.get(EVD_IDX_TEMPLATE_VERSION_NO)))
                    .templateHash(emptyToNull(asString(fields.get(EVD_IDX_TEMPLATE_HASH))))
                    .recordType(recordType)
                    .prevEvidenceId(emptyToNull(asString(fields.get(EVD_IDX_PREV_EVIDENCE_ID))))
                    .fileHash(asString(fields.get(EVD_IDX_FILE_HASH)))
                    .versionNo(asInt(fields.get(EVD_IDX_VERSION_NO), CommonConstants.INITIAL_VERSION_NO))
                    .signerSummary(asString(fields.get(EVD_IDX_SIGNER_SUMMARY)))
                    .chainMode(CHAIN_MODE_FISCO)
                    .anchoredAt(toLocalDateTime(fields.get(EVD_IDX_TIMESTAMP)))
                    .build();
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("FISCO BCOS {} query error", methodName, ex);
            throw new BusinessException(ResultCode.CHAIN_ERROR, "FISCO BCOS query failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Lazily initialize FISCO BCOS 2.x SDK client and transaction processor using double-checked locking.
     */
    private void ensureConnected() {
        if (txProcessor != null) {
            return;
        }

        // Guard one-time SDK connection setup with an explicit private lock
        synchronized (sdkInitLock) {
            if (txProcessor != null) {
                return;
            }
            initSdkConnection();
        }
    }

    /**
     * Build FISCO BCOS 2.x SDK ConfigOption, load configured PEM account when present, and initialize processor.
     */
    private void initSdkConnection() {
        GdapProperties.Fisco fisco = properties.getBlockchain().getFisco();
        try {
            ConfigProperty configProperty = new ConfigProperty();

            Map<String, Object> cryptoMaterial = new HashMap<>(CONFIG_MAP_CAPACITY);
            cryptoMaterial.put("certPath", fisco.getCertPath());
            configProperty.setCryptoMaterial(cryptoMaterial);

            Map<String, Object> network = new HashMap<>(CONFIG_MAP_CAPACITY);
            List<String> peerList = Arrays.stream(fisco.getPeers().split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .toList();
            network.put("peers", peerList);
            configProperty.setNetwork(network);

            int cryptoType = fisco.isUseSmCrypto() ? CryptoType.SM_TYPE : CryptoType.ECDSA_TYPE;
            ConfigOption configOption = new ConfigOption(configProperty, cryptoType);

            this.bcosSdk = new BcosSDK(configOption);
            Client client = bcosSdk.getClient(properties.getBlockchain().getGroupId());

            // Load fixed signing identity from PEM file when configured; otherwise warn and use generated keypair
            if (StringUtils.hasText(fisco.getAccountPemPath())) {
                client.getCryptoSuite().loadAccount(PEM_ACCOUNT_TYPE, fisco.getAccountPemPath().trim(), null);
                this.cryptoKeyPair = client.getCryptoSuite().getCryptoKeyPair();
            } else {
                log.warn(
                        "gdap.blockchain.fisco.account-pem-path is blank; falling back to ephemeral generated keypair"
                );
                this.cryptoKeyPair = client.getCryptoSuite().getCryptoKeyPair();
            }
            this.txProcessor = TransactionProcessorFactory.createAssembleTransactionProcessor(client, cryptoKeyPair);
        } catch (Exception ex) {
            log.error("Failed to initialize FISCO BCOS 2.x SDK connection", ex);
            throw new BusinessException(
                    ResultCode.CHAIN_ERROR,
                    "FISCO BCOS SDK initialization failed: " + ex.getMessage(),
                    ex
            );
        }
    }

    /**
     * Validate and return configured FISCO smart contract address.
     */
    private String requireContractAddress() {
        String contractAddress = properties.getBlockchain().getFisco().getContractAddress();
        if (!StringUtils.hasText(contractAddress)) {
            throw new BusinessException(ResultCode.CHAIN_ERROR, "FISCO contractAddress is not configured");
        }
        return contractAddress.trim();
    }

    /**
     * Ensure organization ID is strictly positive before submitting on-chain transactions.
     */
    private void validatePositiveOrgId(Long orgId) {
        if (orgId == null || orgId <= 0L) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Positive orgId is required for on-chain anchoring");
        }
    }

    /**
     * Unwrap a returned Solidity struct tuple from CallResponse.getReturnObject().
     */
    private List<Object> unwrapTupleFields(List<Object> returnObjects, int expectedCount) {
        if (returnObjects == null || returnObjects.isEmpty()) {
            return Collections.emptyList();
        }
        if (returnObjects.size() == 1) {
            Object first = returnObjects.get(0);
            if (first instanceof List<?> nestedList) {
                return new ArrayList<>(nestedList);
            }
            if (first != null && first.getClass().isArray()) {
                int len = Array.getLength(first);
                List<Object> unpacked = new ArrayList<>(len);
                for (int i = 0; i < len; i++) {
                    unpacked.add(Array.get(first, i));
                }
                return unpacked;
            }
        }
        if (returnObjects.size() >= expectedCount) {
            return returnObjects;
        }
        return Collections.emptyList();
    }

    /**
     * Extract string elements from a dynamic string[] ABI call result.
     */
    private List<String> extractStringList(List<Object> returnObjects) {
        if (returnObjects == null || returnObjects.isEmpty()) {
            return Collections.emptyList();
        }

        Object candidate = returnObjects.size() == 1 ? returnObjects.get(0) : returnObjects;
        if (candidate instanceof List<?> list) {
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                String value = asString(item);
                if (StringUtils.hasText(value)) {
                    result.add(value);
                }
            }
            return result;
        }
        if (candidate != null && candidate.getClass().isArray()) {
            int len = Array.getLength(candidate);
            List<String> result = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                String value = asString(Array.get(candidate, i));
                if (StringUtils.hasText(value)) {
                    result.add(value);
                }
            }
            return result;
        }
        return Collections.emptyList();
    }

    /**
     * Build a non-existent contract evidence response DTO.
     */
    private ChainEvidenceDTO buildNotFoundEvidence(String evidenceId, String contractNo, String fileHash) {
        return ChainEvidenceDTO.builder()
                .exists(false)
                .evidenceId(evidenceId)
                .contractNo(contractNo)
                .fileHash(fileHash)
                .chainMode(CHAIN_MODE_FISCO)
                .build();
    }

    /**
     * Build a non-existent template evidence response DTO.
     */
    private ChainEvidenceDTO buildNotFoundTemplateEvidence(Long orgId, String templateCode, Integer versionNo) {
        return ChainEvidenceDTO.builder()
                .exists(false)
                .orgId(orgId)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                .templateCode(templateCode)
                .templateVersionNo(versionNo)
                .versionNo(versionNo)
                .chainMode(CHAIN_MODE_FISCO)
                .build();
    }

    /**
     * Convert epoch seconds ABI object into LocalDateTime.
     */
    private LocalDateTime toLocalDateTime(Object rawTimestamp) {
        long epochSeconds = rawTimestamp instanceof BigInteger val ? val.longValue() : 0L;
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSeconds), ZoneId.systemDefault());
    }

    /**
     * Convert ABI integer object into Long or null.
     */
    private Long asLong(Object raw) {
        if (raw instanceof BigInteger val) {
            return val.longValue();
        }
        if (raw instanceof Number num) {
            return num.longValue();
        }
        return null;
    }

    /**
     * Convert ABI integer object into int with fallback default.
     */
    private int asInt(Object raw, int defaultValue) {
        if (raw instanceof BigInteger val) {
            return val.intValue();
        }
        if (raw instanceof Number num) {
            return num.intValue();
        }
        return defaultValue;
    }

    /**
     * Convert ABI integer object into Integer when strictly positive, otherwise null.
     */
    private Integer asNullablePositiveInt(Object raw) {
        int val = asInt(raw, 0);
        if (val <= 0) {
            return null;
        }
        return val;
    }

    /**
     * Safely convert ABI string or Utf8String object to Java String.
     */
    private String asString(Object raw) {
        if (raw == null) {
            return "";
        }
        return String.valueOf(raw);
    }

    /**
     * Normalize null string into empty string for Solidity ABI parameters.
     */
    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * Normalize blank strings returned from Solidity into null.
     */
    private String emptyToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value;
    }

    /**
     * Generate a unique prefixed evidence identifier.
     */
    private String generateEvidenceId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_EVIDENCE)
                .toUpperCase();
    }

    /**
     * Parse hex or decimal block number string returned by FISCO receipt.
     */
    private long parseHexOrDecimalBlock(String rawBlockNumber) {
        if (!StringUtils.hasText(rawBlockNumber)) {
            return 0L;
        }
        String trimmed = rawBlockNumber.trim();
        if (trimmed.startsWith(CommonConstants.HEX_PREFIX_LOWER)
                || trimmed.startsWith(CommonConstants.HEX_PREFIX_UPPER)) {
            return Long.parseLong(
                    trimmed.substring(CommonConstants.HEX_PREFIX_LOWER.length()),
                    CommonConstants.HEX_RADIX
            );
        }
        return Long.parseLong(trimmed);
    }

    /**
     * Gracefully stop FISCO BCOS SDK background threads on application shutdown.
     */
    @PreDestroy
    public void shutdown() {
        if (bcosSdk != null) {
            bcosSdk.stopAll();
        }
    }
}
