package com.lxr.gdap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.blockchain.AnchorRequest;
import com.lxr.gdap.blockchain.AnchorResult;
import com.lxr.gdap.blockchain.ChainEvidenceDTO;
import com.lxr.gdap.blockchain.LocalEvidenceGateway;
import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.exception.GlobalExceptionHandler;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.auth.dto.RegisterRequest;
import com.lxr.gdap.module.auth.dto.UserProfileResponse;
import com.lxr.gdap.module.auth.service.AuthService;
import com.lxr.gdap.module.blockchain.dto.VerifyResponse;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.mapper.BlockchainRecordMapper;
import com.lxr.gdap.module.blockchain.mapper.VerifyRecordMapper;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.org.dto.OrgSummaryDTO;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.service.PdfStampService;
import com.lxr.gdap.module.sign.service.SignOrderValidator;
import com.lxr.gdap.security.JwtTokenProvider;
import com.lxr.gdap.security.OrgAccessService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Core verification test suite covering anti-tampering SHA-256 comparison,
 * template anchoring, append-only amendment chaining, multi-org default fallback,
 * enterprise-seal-first signing invariants, global registration, and HTTP status mapping.
 */
class CoreVerificationTests {

    /**
     * Verify 1-byte and multi-byte PDF tampering detection, write-once disk storage, and strict NOT_FOUND/CHAIN_MISMATCH semantics.
     */
    @Test
    void shouldDetectOneByteAndMultiByteTamperingAndEnforceImmutability(@TempDir Path tempDir) throws Exception {
        GdapProperties properties = new GdapProperties();
        properties.getStorage().setBaseDir(tempDir.toString());

        PdfStampService pdfStampService = new PdfStampService();
        ContractStorageService storageService = new ContractStorageService(properties);
        LocalEvidenceGateway gateway = new LocalEvidenceGateway(properties);
        BlockchainEvidenceService evidenceService = new BlockchainEvidenceService(
                gateway,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                properties
        );

        // Generate draft PDF, stamp enterprise seal, then apply employee signature
        byte[] draftPdf = pdfStampService.generateDraftPdf("LC-TEST-001", "Labor Contract Demo", "Standard terms");
        byte[] sealedV2 = pdfStampService.stampSignature(draftPdf, "HR Seal", "EMPLOYER", 1, 1, 320f, 180f, null);
        byte[] finalV3 = pdfStampService.stampSignature(sealedV2, "Employee Zhang", "EMPLOYEE", 2, 1, 320f, 95f, null);

        // Persist immutable final PDF to disk before computing SHA-256
        Path finalPath = storageService.writeImmutableVersionPdf("LC-TEST-001", 3, finalV3);
        String persistedHash = Sha256Utils.sha256Hex(finalPath);
        assertEquals(64, persistedHash.length());

        // Enforce write-once storage invariant: overwriting same version must fail
        BusinessException overwriteEx = assertThrows(
                BusinessException.class,
                () -> storageService.writeImmutableVersionPdf("LC-TEST-001", 3, finalV3)
        );
        assertEquals(ResultCode.CONTRACT_IMMUTABLE.getCode(), overwriteEx.getCode());

        // Anchor persisted hash onto local gateway and verify anti-duplicate anchoring
        AnchorRequest anchorReq = AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT)
                .contractId(1L)
                .contractNo("LC-TEST-001")
                .versionId(3L)
                .versionNo(3)
                .recordType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL)
                .prevEvidenceId("")
                .fileHash(persistedHash)
                .signerSummary("1:EMPLOYER:HR Seal;2:EMPLOYEE:Employee Zhang")
                .build();
        AnchorResult anchorRes = gateway.anchorEvidence(anchorReq);
        assertEquals("LOCAL", anchorRes.getChainMode());
        assertEquals("CONFIRMED", anchorRes.getChainStatus());

        BusinessException dupAnchorEx = assertThrows(
                BusinessException.class,
                () -> gateway.anchorEvidence(anchorReq)
        );
        assertEquals(ResultCode.CONTRACT_IMMUTABLE.getCode(), dupAnchorEx.getCode());

        // Build confirmed DB record and live chain snapshot
        BlockchainRecord dbRecord = new BlockchainRecord();
        dbRecord.setContractId(1L);
        dbRecord.setFileHash(persistedHash);
        dbRecord.setChainStatus("CONFIRMED");
        ChainEvidenceDTO chainDto = gateway.queryEvidenceByContractNo("LC-TEST-001");

        // Exact unmodified final PDF -> MATCHED
        byte[] onDiskBytes = Files.readAllBytes(finalPath);
        BlockchainEvidenceService.VerificationVerdict matchedVerdict =
                evidenceService.evaluateVerification(Sha256Utils.sha256Hex(onDiskBytes), dbRecord, chainDto);
        assertEquals("MATCHED", matchedVerdict.result());

        // Single 1-byte tamper -> TAMPERED
        byte[] oneByteTampered = Arrays.copyOf(onDiskBytes, onDiskBytes.length);
        oneByteTampered[oneByteTampered.length / 2] = (byte) (oneByteTampered[oneByteTampered.length / 2] ^ 0x01);
        String oneByteHash = Sha256Utils.sha256Hex(oneByteTampered);
        assertNotEquals(persistedHash, oneByteHash);
        BlockchainEvidenceService.VerificationVerdict oneByteVerdict =
                evidenceService.evaluateVerification(oneByteHash, dbRecord, chainDto);
        assertEquals("TAMPERED", oneByteVerdict.result());

        // Multi-byte tamper -> TAMPERED
        byte[] multiByteTampered = Arrays.copyOf(onDiskBytes, onDiskBytes.length);
        for (int i = 10; i < 26 && i < multiByteTampered.length; i++) {
            multiByteTampered[i] = (byte) (multiByteTampered[i] ^ 0x5A);
        }
        String multiByteHash = Sha256Utils.sha256Hex(multiByteTampered);
        assertNotEquals(persistedHash, multiByteHash);
        BlockchainEvidenceService.VerificationVerdict multiByteVerdict =
                evidenceService.evaluateVerification(multiByteHash, dbRecord, chainDto);
        assertEquals("TAMPERED", multiByteVerdict.result());

        // Unanchored file -> NOT_FOUND, never MATCHED
        ChainEvidenceDTO missingChain = gateway.queryEvidenceByContractNo("LC-NON-EXISTENT");
        BlockchainEvidenceService.VerificationVerdict notFoundVerdict =
                evidenceService.evaluateVerification(persistedHash, null, missingChain);
        assertEquals("NOT_FOUND", notFoundVerdict.result());

        // DB vs Chain hash disagreement -> CHAIN_MISMATCH
        BlockchainRecord corruptedDb = new BlockchainRecord();
        corruptedDb.setFileHash(oneByteHash);
        corruptedDb.setChainStatus("CONFIRMED");
        BlockchainEvidenceService.VerificationVerdict mismatchVerdict =
                evidenceService.evaluateVerification(persistedHash, corruptedDb, chainDto);
        assertEquals("CHAIN_MISMATCH", mismatchVerdict.result());
    }

    /**
     * Verify template anchoring, duplicate template rejection, and append-only prevEvidenceId contract chaining.
     */
    @Test
    void shouldAnchorTemplatesAndAppendContractAmendmentChainWithoutOverwriting() {
        GdapProperties properties = new GdapProperties();
        LocalEvidenceGateway gateway = new LocalEvidenceGateway(properties);
        PdfStampService pdfStampService = new PdfStampService();

        // Anchor published template version 1
        byte[] tplPdf = pdfStampService.generateDraftPdf("TPL-001", "Standard Labor Template", "v1 body");
        String tplHash = Sha256Utils.sha256Hex(tplPdf);
        AnchorRequest tplReq = AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_TEMPLATE)
                .templateCode("TPL-001")
                .templateVersionNo(1)
                .fileHash(tplHash)
                .signerSummary("publisher:hr_admin")
                .build();
        AnchorResult tplRes = gateway.anchorTemplate(tplReq);
        assertEquals("CONFIRMED", tplRes.getChainStatus());

        ChainEvidenceDTO queriedTpl = gateway.queryTemplateEvidence(1001L, "TPL-001", 1);
        assertTrue(queriedTpl.isExists());
        assertEquals(tplHash, queriedTpl.getFileHash());

        assertThrows(BusinessException.class, () -> gateway.anchorTemplate(tplReq));

        // Anchor original contract referencing anchored template hash
        byte[] v1Pdf = pdfStampService.generateDraftPdf("LC-CHAIN-001", "Employee Contract v1", "Salary 10000");
        String v1Hash = Sha256Utils.sha256Hex(v1Pdf);
        AnchorResult v1Res = gateway.anchorEvidence(AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT)
                .contractId(1L)
                .contractNo("LC-CHAIN-001")
                .versionId(11L)
                .versionNo(1)
                .templateCode("TPL-001")
                .templateVersionNo(1)
                .templateHash(tplHash)
                .recordType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL)
                .prevEvidenceId("")
                .fileHash(v1Hash)
                .signerSummary("1:EMPLOYER:Boss;2:EMPLOYEE:Zhang")
                .build());

        // Reject broken prevEvidenceId chain link on amendment
        byte[] v2Pdf = pdfStampService.generateDraftPdf("LC-CHAIN-001", "Employee Contract v2", "Salary 12000");
        String v2Hash = Sha256Utils.sha256Hex(v2Pdf);
        assertThrows(BusinessException.class, () -> gateway.anchorEvidence(AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT)
                .contractId(1L)
                .contractNo("LC-CHAIN-001")
                .versionId(12L)
                .versionNo(2)
                .templateCode("TPL-001")
                .templateVersionNo(1)
                .templateHash(tplHash)
                .recordType(ContractWorkflowConstants.VERSION_TYPE_AMENDMENT)
                .prevEvidenceId("EVD-WRONG")
                .fileHash(v2Hash)
                .signerSummary("1:EMPLOYER:Boss;2:EMPLOYEE:Zhang")
                .build()));

        // Valid append-only amendment links prevEvidenceId -> v1.evidenceId while preserving v1
        AnchorResult v2Res = gateway.anchorEvidence(AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_AMENDMENT)
                .contractId(1L)
                .contractNo("LC-CHAIN-001")
                .versionId(12L)
                .versionNo(2)
                .templateCode("TPL-001")
                .templateVersionNo(1)
                .templateHash(tplHash)
                .recordType(ContractWorkflowConstants.VERSION_TYPE_AMENDMENT)
                .prevEvidenceId(v1Res.getEvidenceId())
                .fileHash(v2Hash)
                .signerSummary("1:EMPLOYER:Boss;2:EMPLOYEE:Zhang")
                .build());

        List<ChainEvidenceDTO> history = gateway.queryContractHistory("LC-CHAIN-001");
        assertEquals(2, history.size());
        assertEquals(v1Res.getEvidenceId(), history.get(0).getEvidenceId());
        assertEquals(v2Res.getEvidenceId(), history.get(1).getEvidenceId());
        assertEquals(v1Res.getEvidenceId(), history.get(1).getPrevEvidenceId());

        // Reverse lookup by historical file hash still resolves v1 cleanly
        ChainEvidenceDTO byV1Hash = gateway.queryEvidenceByFileHash(v1Hash);
        assertTrue(byV1Hash.isExists());
        assertEquals(v1Res.getEvidenceId(), byV1Hash.getEvidenceId());
    }

    /**
     * Verify enterprise-seal-first sequence, duplicate rejection, assignee check, and anchored immutability invariants.
     */
    @Test
    void shouldEnforceSignOrderAndImmutabilityInvariants() {
        SignOrderValidator validator = new SignOrderValidator();

        LaborContract contract = new LaborContract();
        contract.setId(10L);
        contract.setOrgId(1001L);
        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SEAL);
        contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);

        SignTask sealTask = new SignTask();
        sealTask.setId(101L);
        sealTask.setOrgId(1001L);
        sealTask.setContractId(10L);
        sealTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP);
        sealTask.setSignOrder(1);
        sealTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);

        SignTask employeeTask = new SignTask();
        employeeTask.setId(102L);
        employeeTask.setOrgId(1001L);
        employeeTask.setContractId(10L);
        employeeTask.setTaskType(ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN);
        employeeTask.setAssigneeUserId(3003L);
        employeeTask.setSignOrder(2);
        employeeTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_WAITING);

        List<SignTask> tasks = List.of(sealTask, employeeTask);

        // Cross-org seal attempt rejected
        BusinessException crossOrgEx = assertThrows(
                BusinessException.class,
                () -> validator.validateSealExecution(contract, sealTask, 9999L)
        );
        assertEquals(ResultCode.FORBIDDEN.getCode(), crossOrgEx.getCode());

        // Valid enterprise seal check passes
        validator.validateSealExecution(contract, sealTask, 1001L);

        // Reject employee signing before enterprise seal completes
        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN);
        BusinessException outOfOrder = assertThrows(
                BusinessException.class,
                () -> validator.validateSignExecution(contract, employeeTask, tasks, 3003L)
        );
        assertEquals(ResultCode.SIGN_ORDER_VIOLATION.getCode(), outOfOrder.getCode());

        // Complete seal and activate employee signing
        sealTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_COMPLETED);
        employeeTask.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);

        // Reject wrong assignee
        BusinessException wrongAssignee = assertThrows(
                BusinessException.class,
                () -> validator.validateSignExecution(contract, employeeTask, tasks, 3002L)
        );
        assertEquals(ResultCode.FORBIDDEN.getCode(), wrongAssignee.getCode());

        // Valid employee execution passes
        validator.validateSignExecution(contract, employeeTask, tasks, 3003L);

        // Anchored final version cannot be mutated or revoked
        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN);
        contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
        ContractVersion finalVersion = new ContractVersion();
        finalVersion.setIsFinal(1);
        finalVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED);
        finalVersion.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED);

        BusinessException immutableEx = assertThrows(
                BusinessException.class,
                () -> validator.assertContractMutable(contract, finalVersion)
        );
        assertEquals(ResultCode.CONTRACT_IMMUTABLE.getCode(), immutableEx.getCode());
    }

    /**
     * Verify Feishu/DingTalk-style default organization fallback decision tree.
     */
    @Test
    void shouldResolveDefaultOrgWithActiveAndStaleFallbacks() {
        OrgAccessService service = new OrgAccessService(
                null, null, null, null, null, null, null, null, null, null
        );
        OrgSummaryDTO org1 = OrgSummaryDTO.builder().orgId(1001L).orgName("Org 1").build();
        OrgSummaryDTO org2 = OrgSummaryDTO.builder().orgId(1002L).orgName("Org 2").build();

        // Valid default stays selected
        assertEquals(1002L, service.resolveDefaultOrgId(1002L, List.of(org1, org2)));

        // Stale default with multiple active orgs falls back to picker (null)
        assertNull(service.resolveDefaultOrgId(9999L, List.of(org1, org2)));

        // No default with single active org auto-enters sole org
        assertEquals(1001L, service.resolveDefaultOrgId(null, List.of(org1)));

        // Stale default with single remaining active org auto-enters remaining org
        assertEquals(1002L, service.resolveDefaultOrgId(1001L, List.of(org2)));

        // Zero active orgs -> personal workspace (null)
        assertNull(service.resolveDefaultOrgId(1001L, Collections.emptyList()));
    }

    /**
     * Collect quantitative pure SHA-256 + local gateway anchoring latency metrics over 20 runs.
     */
    @Test
    void shouldMeasurePureHashAndChainLatencyMetrics() {
        GdapProperties properties = new GdapProperties();
        PdfStampService pdfStampService = new PdfStampService();
        LocalEvidenceGateway gateway = new LocalEvidenceGateway(properties);

        int runs = 20;
        List<Long> pureMicros = new ArrayList<>(runs);

        for (int i = 1; i <= runs; i++) {
            String contractNo = "LC-BENCH-" + String.format("%03d", i);
            byte[] pdf = pdfStampService.generateDraftPdf(contractNo, "Benchmark Contract #" + i, "Latency measurement");

            long startNanos = System.nanoTime();
            String hash = Sha256Utils.sha256Hex(pdf);
            AnchorResult result = gateway.anchorEvidence(AnchorRequest.builder()
                    .orgId(1001L)
                    .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT)
                    .contractId((long) i)
                    .contractNo(contractNo)
                    .versionId((long) i)
                    .versionNo(1)
                    .recordType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL)
                    .prevEvidenceId("")
                    .fileHash(hash)
                    .signerSummary("1:EMPLOYER:HR;2:EMPLOYEE:Emp")
                    .build());
            long elapsedMicros = (System.nanoTime() - startNanos) / 1_000L;

            assertEquals("LOCAL", result.getChainMode());
            assertEquals("CONFIRMED", result.getChainStatus());
            pureMicros.add(elapsedMicros);
        }

        Collections.sort(pureMicros);
        long minUs = pureMicros.get(0);
        long maxUs = pureMicros.get(pureMicros.size() - 1);
        long p95Us = pureMicros.get((int) Math.ceil(runs * 0.95) - 1);
        double avgUs = pureMicros.stream().mapToLong(Long::longValue).average().orElse(0.0);

        System.out.printf(
                "[GDAP-BENCH] Pure SHA-256 + LocalAnchor (%d runs): min=%dus, avg=%.2fus, p95=%dus, max=%dus%n",
                runs, minUs, avgUs, p95Us, maxUs
        );
        assertTrue(avgUs >= 0.0);
    }

    /**
     * Verify all seeded BCrypt hashes in data-init-postgresql.sql match the documented dev password.
     */
    @Test
    void shouldValidateSeedAccountBcryptHashes() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        assertTrue(encoder.matches("Gdap@2026", "$2a$10$gGIPj/CC073a8q2IIgjnUewC1b2uWRKevY.exaAkvJF/31tSbGQym"));
        assertTrue(encoder.matches("Gdap@2026", "$2a$10$y1ZaQ75cq2m8jhFMj1vKz..lPVw9j8JYPq4SFbiPjL9zVJZfDbNEC"));
        assertTrue(encoder.matches("Gdap@2026", "$2a$10$tnnun5oTbGAkPwZ8TnTw8uvjQWut54lB0gCorjz9Z.0ihlf7VSTnG"));
    }

    /**
     * Verify public registration creates a global natural-person account decoupled from organization and role.
     */
    @Test
    void shouldAllowGlobalNaturalPersonRegistration() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
        CacheSupportService cacheSupport = mock(CacheSupportService.class);
        OrgAccessService orgAccessService = mock(OrgAccessService.class);
        BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        GdapProperties properties = new GdapProperties();
        AuthService authService = new AuthService(
                userMapper,
                passwordEncoder,
                jwtTokenProvider,
                cacheSupport,
                orgAccessService,
                properties
        );

        when(userMapper.selectCount(any())).thenReturn(0L);

        RegisterRequest request = new RegisterRequest();
        request.setUsername("global_user_1");
        request.setPassword("Test@123456");
        request.setRealName("Global User");
        request.setPhone("13900001111");

        UserProfileResponse profile = authService.register(request);
        assertEquals("global_user_1", profile.getUsername());
        assertNull(profile.getDefaultOrgId());

        ArgumentCaptor<SysUser> savedUserCaptor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).insert(savedUserCaptor.capture());
        assertTrue(passwordEncoder.matches("Test@123456", savedUserCaptor.getValue().getPasswordHash()));
    }

    /**
     * Verify Jackson serialization of SysUser never exposes passwordHash even when populated on the entity.
     */
    @Test
    void shouldNeverSerializeSysUserPasswordHash() throws Exception {
        SysUser user = new SysUser();
        user.setId(42L);
        user.setUsername("boss_lin");
        user.setRealName("Boss Lin");
        user.setPasswordHash("$2a$10$sensitiveBcryptHashShouldNeverLeak1234567890");

        ObjectMapper objectMapper = new ObjectMapper();
        String json = objectMapper.writeValueAsString(user);

        assertFalse(json.contains("passwordHash"));
        assertFalse(json.contains("sensitiveBcryptHashShouldNeverLeak"));
        assertTrue(json.contains("\"username\":\"boss_lin\""));
    }

    /**
     * Verify GlobalExceptionHandler maps all standard and multi-tenant domain ResultCodes to matching HTTP status codes.
     */
    @Test
    void shouldMapBusinessExceptionResultCodesToSemanticHttpStatuses() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        assertBusinessExceptionStatus(handler, ResultCode.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        assertBusinessExceptionStatus(handler, ResultCode.ORG_CONTEXT_REQUIRED, HttpStatus.BAD_REQUEST);
        assertBusinessExceptionStatus(handler, ResultCode.INVITATION_INVALID, HttpStatus.BAD_REQUEST);
        assertBusinessExceptionStatus(handler, ResultCode.UNAUTHORIZED, HttpStatus.UNAUTHORIZED);
        assertBusinessExceptionStatus(handler, ResultCode.FORBIDDEN, HttpStatus.FORBIDDEN);
        assertBusinessExceptionStatus(handler, ResultCode.ORG_ACCESS_REVOKED, HttpStatus.FORBIDDEN);
        assertBusinessExceptionStatus(handler, ResultCode.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        assertBusinessExceptionStatus(handler, ResultCode.NOT_FOUND, HttpStatus.NOT_FOUND);
        assertBusinessExceptionStatus(handler, ResultCode.CONFLICT, HttpStatus.CONFLICT);
        assertBusinessExceptionStatus(handler, ResultCode.CONTRACT_IMMUTABLE, HttpStatus.CONFLICT);
        assertBusinessExceptionStatus(handler, ResultCode.SIGN_ORDER_VIOLATION, HttpStatus.CONFLICT);
        assertBusinessExceptionStatus(handler, ResultCode.DEFAULT_ORG_INVALID, HttpStatus.CONFLICT);
        assertBusinessExceptionStatus(handler, ResultCode.AMENDMENT_CONFLICT, HttpStatus.CONFLICT);
        assertBusinessExceptionStatus(handler, ResultCode.CHAIN_ERROR, HttpStatus.BAD_GATEWAY);
        assertBusinessExceptionStatus(handler, ResultCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    /**
     * Verify uploaded PDF verification resolves optional business contractNo (LC-...) into contract primary key.
     */
    @Test
    void shouldVerifyUploadedFileUsingOptionalContractNoAndPreserveContractIdCompatibility() {
        GdapProperties properties = new GdapProperties();
        LocalEvidenceGateway gateway = new LocalEvidenceGateway(properties);
        LaborContractMapper contractMapper = mock(LaborContractMapper.class);
        BlockchainRecordMapper blockchainMapper = mock(BlockchainRecordMapper.class);
        VerifyRecordMapper verifyRecordMapper = mock(VerifyRecordMapper.class);
        CacheSupportService cacheSupport = mock(CacheSupportService.class);
        BlockchainEvidenceService evidenceService = new BlockchainEvidenceService(
                gateway,
                contractMapper,
                null,
                null,
                blockchainMapper,
                verifyRecordMapper,
                cacheSupport,
                null,
                properties
        );

        when(cacheSupport.tryAcquireLock(anyString(), anyString(), anyLong())).thenReturn(true);

        PdfStampService pdfStampService = new PdfStampService();
        byte[] finalPdf = pdfStampService.generateDraftPdf("LC-2026-0099", "Contract No Verify Test", "Terms");
        String expectedHash = Sha256Utils.sha256Hex(finalPdf);

        AnchorResult anchorRes = gateway.anchorEvidence(AnchorRequest.builder()
                .orgId(1001L)
                .bizType(ContractWorkflowConstants.CHAIN_BIZ_TYPE_CONTRACT)
                .contractId(99L)
                .contractNo("LC-2026-0099")
                .versionId(199L)
                .versionNo(3)
                .recordType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL)
                .prevEvidenceId("")
                .fileHash(expectedHash)
                .signerSummary("1:EMPLOYER:HR;2:EMPLOYEE:Emp")
                .build());

        LaborContract contract = new LaborContract();
        contract.setId(99L);
        contract.setOrgId(1001L);
        contract.setContractNo("LC-2026-0099");

        BlockchainRecord confirmedRecord = new BlockchainRecord();
        confirmedRecord.setId(501L);
        confirmedRecord.setOrgId(1001L);
        confirmedRecord.setContractId(99L);
        confirmedRecord.setFileHash(expectedHash);
        confirmedRecord.setChainStatus("CONFIRMED");
        confirmedRecord.setTxHash(anchorRes.getTxHash());
        confirmedRecord.setBlockNumber(anchorRes.getBlockNumber());

        when(contractMapper.selectOne(any())).thenReturn(contract);
        when(contractMapper.selectById(99L)).thenReturn(contract);
        when(blockchainMapper.selectOne(any())).thenReturn(confirmedRecord);

        // Verify exact PDF via contractNo only -> MATCHED
        VerifyResponse matchedByNo = evidenceService.verifyUploadedFile(
                null,
                "LC-2026-0099",
                "contract_v3.pdf",
                finalPdf,
                10L,
                "127.0.0.1"
        );
        assertEquals("MATCHED", matchedByNo.getVerifyResult());
        assertEquals(99L, matchedByNo.getContractId());
        assertEquals("LC-2026-0099", matchedByNo.getContractNo());

        // Verify 1-byte tampered PDF via contractNo -> TAMPERED
        byte[] tamperedPdf = Arrays.copyOf(finalPdf, finalPdf.length);
        tamperedPdf[tamperedPdf.length / 2] = (byte) (tamperedPdf[tamperedPdf.length / 2] ^ 0x01);
        VerifyResponse tamperedByNo = evidenceService.verifyUploadedFile(
                null,
                "LC-2026-0099",
                "contract_v3_tampered.pdf",
                tamperedPdf,
                10L,
                "127.0.0.1"
        );
        assertEquals("TAMPERED", tamperedByNo.getVerifyResult());
        assertEquals(99L, tamperedByNo.getContractId());

        // Reject conflicting contractId and contractNo parameters
        BusinessException mismatchParamEx = assertThrows(
                BusinessException.class,
                () -> evidenceService.verifyUploadedFile(
                        99L,
                        "LC-OTHER-0001",
                        "contract_v3.pdf",
                        finalPdf,
                        10L,
                        "127.0.0.1"
                )
        );
        assertEquals(ResultCode.BAD_REQUEST.getCode(), mismatchParamEx.getCode());

        // Nonexistent contractNo must NOT falsely match another contract by global hash
        when(contractMapper.selectOne(any())).thenReturn(null);
        VerifyResponse unknownContractNoRes = evidenceService.verifyUploadedFile(
                null,
                "LC-NON-EXISTENT",
                "contract_v3.pdf",
                finalPdf,
                10L,
                "127.0.0.1"
        );
        assertEquals("NOT_FOUND", unknownContractNoRes.getVerifyResult());
        assertNull(unknownContractNoRes.getContractId());
        assertEquals("LC-NON-EXISTENT", unknownContractNoRes.getContractNo());
    }

    /**
     * Verify PdfStampService renders Chinese text with CJK font when available and falls back safely to ASCII mode.
     */
    @Test
    void shouldRenderChinesePdfWhenCjkFontAvailableAndFallbackSafelyWhenDisabled() throws Exception {
        PdfStampService defaultService = new PdfStampService();
        byte[] draftPdf = defaultService.generateDraftPdf("LC-CN-001", "标准劳动合同", "甲方与乙方签署劳动合同条款");
        byte[] stampedPdf = defaultService.stampSignature(draftPdf, "张三", "EMPLOYEE", 1, 1, 320f, 160f, null);
        assertTrue(stampedPdf.length > 0);

        if (defaultService.isCjkFontAvailable()) {
            try (PDDocument doc = Loader.loadPDF(stampedPdf)) {
                String extracted = new PDFTextStripper().getText(doc);
                assertTrue(extracted.contains("标准劳动合同"));
                assertTrue(extracted.contains("张三"));
            }
        }

        GdapProperties fallbackProps = new GdapProperties();
        fallbackProps.getPdf().setCjkFontPath("NONE");
        PdfStampService fallbackService = new PdfStampService(fallbackProps);
        assertFalse(fallbackService.isCjkFontAvailable());

        byte[] fallbackDraft = fallbackService.generateDraftPdf("LC-CN-002", "中文兜底测试", "摘要内容");
        byte[] fallbackStamped = fallbackService.stampSignature(fallbackDraft, "李四", "EMPLOYEE", 1, 1, 320f, 160f, null);
        assertTrue(fallbackStamped.length > 0);
    }

    /**
     * Assert GlobalExceptionHandler maps a BusinessException ResultCode to the expected HTTP status and Result body.
     */
    private void assertBusinessExceptionStatus(
            GlobalExceptionHandler handler,
            ResultCode resultCode,
            HttpStatus expectedStatus
    ) {
        String detailMessage = "Detail for " + resultCode.name();
        ResponseEntity<Result<Void>> response = handler.handleBusinessException(
                new BusinessException(resultCode, detailMessage)
        );
        assertEquals(expectedStatus, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_JSON, response.getHeaders().getContentType());
        assertNotNull(response.getBody());
        assertEquals(resultCode.getCode(), response.getBody().getCode());
        assertEquals(detailMessage, response.getBody().getMessage());
    }
}
