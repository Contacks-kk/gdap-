package com.lxr.gdap.module.contract.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.api.PageResult;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.common.util.PageParamUtils;
import com.lxr.gdap.common.util.Sha256Utils;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.module.blockchain.entity.BlockchainRecord;
import com.lxr.gdap.module.blockchain.mapper.BlockchainRecordMapper;
import com.lxr.gdap.module.blockchain.service.BlockchainEvidenceService;
import com.lxr.gdap.module.contract.dto.BatchLaunchItem;
import com.lxr.gdap.module.contract.dto.BatchLaunchRequest;
import com.lxr.gdap.module.contract.dto.BatchLaunchResponse;
import com.lxr.gdap.module.contract.dto.ContractCreateRequest;
import com.lxr.gdap.module.contract.dto.ContractDetailResponse;
import com.lxr.gdap.module.contract.dto.ContractHistoryItem;
import com.lxr.gdap.module.contract.dto.ContractOriginalSummaryDTO;
import com.lxr.gdap.module.contract.dto.ContractSignerItem;
import com.lxr.gdap.module.contract.dto.ContractSignerPairDTO;
import com.lxr.gdap.module.contract.dto.ContractTimelineResponse;
import com.lxr.gdap.module.contract.dto.OriginalParticipantDTO;
import com.lxr.gdap.module.contract.dto.TemplateSnapshotInfo;
import com.lxr.gdap.module.contract.entity.ContractAmendment;
import com.lxr.gdap.module.contract.entity.ContractSigner;
import com.lxr.gdap.module.contract.entity.ContractTemplate;
import com.lxr.gdap.module.contract.entity.ContractTemplateVersion;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.entity.SignBatch;
import com.lxr.gdap.module.contract.mapper.ContractAmendmentMapper;
import com.lxr.gdap.module.contract.mapper.ContractSignerMapper;
import com.lxr.gdap.module.contract.mapper.ContractTemplateMapper;
import com.lxr.gdap.module.contract.mapper.ContractTemplateVersionMapper;
import com.lxr.gdap.module.contract.mapper.ContractVersionMapper;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.contract.mapper.SignBatchMapper;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.OrgSeal;
import com.lxr.gdap.module.org.entity.SysDepartment;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.OrgSealMapper;
import com.lxr.gdap.module.org.mapper.SysDepartmentMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.module.sign.service.PdfStampService;
import com.lxr.gdap.module.sign.service.SignOrderValidator;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Multi-tenant labor contract lifecycle service supporting published templates, batch launch, and seal-first workflow.
 */
@Service
public class ContractService {

    private static final DateTimeFormatter NO_TIME_FORMAT =
            DateTimeFormatter.ofPattern(CommonConstants.COMPACT_TIME_PATTERN);

    private final LaborContractMapper contractMapper;
    private final ContractSignerMapper signerMapper;
    private final ContractVersionMapper versionMapper;
    private final ContractTemplateMapper templateMapper;
    private final ContractTemplateVersionMapper templateVersionMapper;
    private final SignBatchMapper signBatchMapper;
    private final ContractAmendmentMapper amendmentMapper;
    private final SignTaskMapper signTaskMapper;
    private final BlockchainRecordMapper blockchainRecordMapper;
    private final OrgSealMapper orgSealMapper;
    private final OrgMemberMapper orgMemberMapper;
    private final SysOrganizationMapper organizationMapper;
    private final SysUserMapper userMapper;
    private final SysDepartmentMapper departmentMapper;
    private final BlockchainEvidenceService blockchainEvidenceService;
    private final PdfStampService pdfStampService;
    private final ContractStorageService storageService;
    private final SignOrderValidator signOrderValidator;
    private final NotificationService notificationService;
    private final CacheSupportService cacheSupportService;
    private final ObjectMapper objectMapper;

    /**
     * Construct labor contract service with required mappers and collaborators.
     */
    public ContractService(
            LaborContractMapper contractMapper,
            ContractSignerMapper signerMapper,
            ContractVersionMapper versionMapper,
            ContractTemplateMapper templateMapper,
            ContractTemplateVersionMapper templateVersionMapper,
            SignBatchMapper signBatchMapper,
            ContractAmendmentMapper amendmentMapper,
            SignTaskMapper signTaskMapper,
            BlockchainRecordMapper blockchainRecordMapper,
            OrgSealMapper orgSealMapper,
            OrgMemberMapper orgMemberMapper,
            SysOrganizationMapper organizationMapper,
            SysUserMapper userMapper,
            SysDepartmentMapper departmentMapper,
            BlockchainEvidenceService blockchainEvidenceService,
            PdfStampService pdfStampService,
            ContractStorageService storageService,
            SignOrderValidator signOrderValidator,
            NotificationService notificationService,
            CacheSupportService cacheSupportService,
            ObjectMapper objectMapper
    ) {
        this.contractMapper            = contractMapper;
        this.signerMapper              = signerMapper;
        this.versionMapper             = versionMapper;
        this.templateMapper            = templateMapper;
        this.templateVersionMapper     = templateVersionMapper;
        this.signBatchMapper           = signBatchMapper;
        this.amendmentMapper           = amendmentMapper;
        this.signTaskMapper            = signTaskMapper;
        this.blockchainRecordMapper    = blockchainRecordMapper;
        this.orgSealMapper             = orgSealMapper;
        this.orgMemberMapper           = orgMemberMapper;
        this.organizationMapper        = organizationMapper;
        this.userMapper                = userMapper;
        this.departmentMapper          = departmentMapper;
        this.blockchainEvidenceService = blockchainEvidenceService;
        this.pdfStampService           = pdfStampService;
        this.storageService            = storageService;
        this.signOrderValidator        = signOrderValidator;
        this.notificationService       = notificationService;
        this.cacheSupportService       = cacheSupportService;
        this.objectMapper              = objectMapper;
    }

    /**
     * Create a draft labor contract bound strictly to a PUBLISHED and CONFIRMED template version of the active org.
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractDetailResponse createContract(ContractCreateRequest request, LoginUser operator) {
        Long orgId = OrgContext.requireOrgId();
        Long initiatorMemberId = OrgContext.getMemberIdOrNull();

        ContractTemplateVersion templateVersion = requirePublishedTemplateVersion(request.getTemplateVersionId(), orgId);
        ContractTemplate template = templateMapper.selectById(templateVersion.getTemplateId());
        List<ContractSignerItem> normalizedSigners = normalizeAndValidateSigners(request, orgId);

        String renderedBody = buildContractBody(templateVersion, request.getVariables(), request.getContentSummary());
        LaborContract contract = persistSingleContract(
                orgId,
                initiatorMemberId,
                operator.getUserId(),
                template,
                templateVersion,
                null,
                request.getTitle(),
                request.getContractType(),
                request.getEffectiveDate(),
                request.getExpireDate(),
                request.getRemark(),
                renderedBody,
                normalizedSigners
        );

        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
        return getContractDetail(contract.getId(), operator.getUserId());
    }

    /**
     * Create a sign_batch header and generate one independent labor_contract per target employee.
     */
    @Transactional(rollbackFor = Exception.class)
    public BatchLaunchResponse batchLaunch(BatchLaunchRequest request, LoginUser operator) {
        Long orgId = OrgContext.requireOrgId();
        Long initiatorMemberId = OrgContext.getMemberIdOrNull();

        ContractTemplateVersion templateVersion = requirePublishedTemplateVersion(request.getTemplateVersionId(), orgId);
        ContractTemplate template = templateMapper.selectById(templateVersion.getTemplateId());
        if (request.getSealId() != null) {
            requireOrgSeal(request.getSealId(), orgId);
        }

        // Persist batch launch header scoped strictly to orgId
        LocalDateTime now = LocalDateTime.now();
        SignBatch batch = new SignBatch();
        batch.setOrgId(orgId);
        batch.setBatchNo(generateNo(CommonConstants.BATCH_NO_PREFIX, now));
        batch.setTemplateVersionId(templateVersion.getId());
        batch.setTitle(request.getTitle().trim());
        batch.setTotalCount(request.getItems().size());
        batch.setCompletedCount(0);
        batch.setStatus(ContractWorkflowConstants.BATCH_STATUS_RUNNING);
        batch.setCreatedByMemberId(initiatorMemberId);
        batch.setCreatedAt(now);
        batch.setUpdatedAt(now);
        signBatchMapper.insert(batch);

        // Generate 1 independent contract per employee item
        List<LaborContract> createdContracts = new ArrayList<>(request.getItems().size());
        boolean autoSubmit = Boolean.TRUE.equals(request.getAutoSubmit());

        for (BatchLaunchItem item : request.getItems()) {
            Long empMemberId = resolveOrgMemberId(orgId, item.getEmployeeMemberId(), item.getEmployeeUserId());
            List<ContractSignerItem> signers = buildSealFirstSigners(
                    request.getSealId(),
                    empMemberId,
                    item.getEmployeeUserId(),
                    item.getEmployeeName(),
                    item.getEmployeePhone(),
                    item.getSignDeadline() != null ? item.getSignDeadline() : request.getSignDeadline()
            );

            String contractTitle = StringUtils.hasText(item.getTitle())
                    ? item.getTitle().trim()
                    : request.getTitle().trim() + " - " + item.getEmployeeName().trim();
            LocalDate effectiveDate = item.getEffectiveDate() != null ? item.getEffectiveDate() : request.getEffectiveDate();
            LocalDate expireDate = item.getExpireDate() != null ? item.getExpireDate() : request.getExpireDate();
            String remark = StringUtils.hasText(item.getRemark()) ? item.getRemark() : request.getRemark();
            String renderedBody = buildContractBody(templateVersion, item.getVariables(), null);

            LaborContract contract = persistSingleContract(
                    orgId,
                    initiatorMemberId,
                    operator.getUserId(),
                    template,
                    templateVersion,
                    batch.getId(),
                    contractTitle,
                    request.getContractType(),
                    effectiveDate,
                    expireDate,
                    remark,
                    renderedBody,
                    signers
            );

            if (autoSubmit) {
                submitForSigning(contract.getId(), operator.getUserId());
                contract = requireOrgContract(contract.getId(), orgId);
            }
            createdContracts.add(contract);
        }

        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
        return BatchLaunchResponse.builder()
                .batch(batch)
                .contracts(createdContracts)
                .build();
    }

    /**
     * Paginate batch launches strictly scoped to the active organization.
     */
    public PageResult<SignBatch> pageBatches(long pageNum, long pageSize) {
        Long orgId = OrgContext.requireOrgId();
        Page<SignBatch> page = signBatchMapper.selectPage(
                PageParamUtils.buildPage(pageNum, pageSize),
                new LambdaQueryWrapper<SignBatch>()
                        .eq(SignBatch::getOrgId, orgId)
                        .orderByDesc(SignBatch::getCreatedAt)
        );
        return PageResult.of(page);
    }

    /**
     * Submit a DRAFT contract into enterprise-seal-first flow (DRAFT -> PENDING_SEAL).
     */
    @Transactional(rollbackFor = Exception.class)
    public ContractDetailResponse submitForSigning(Long contractId, Long operatorUserId) {
        Long orgId = OrgContext.requireOrgId();
        LaborContract contract = requireOrgContract(contractId, orgId);
        ContractVersion finalVersion = findFinalVersion(contractId);
        signOrderValidator.assertContractMutable(contract, finalVersion);

        if (!ContractWorkflowConstants.CONTRACT_STATUS_DRAFT.equals(contract.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT, "Only DRAFT contracts can be submitted for signing");
        }

        List<ContractSigner> signers = signerMapper.selectList(
                new LambdaQueryWrapper<ContractSigner>()
                        .eq(ContractSigner::getContractId, contractId)
                        .orderByAsc(ContractSigner::getSignOrder)
        );
        if (signers == null || signers.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Contract has no signers configured");
        }
        if (!ContractWorkflowConstants.SIGNER_ROLE_EMPLOYER.equals(signers.get(0).getSignerRole())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Enterprise-seal-first invariant violated: order #1 signer must be EMPLOYER"
            );
        }

        // Create SEAL_STAMP (order 1, PENDING) and EMPLOYEE_SIGN (order 2+, WAITING) tasks
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < signers.size(); i++) {
            ContractSigner signer = signers.get(i);
            SignTask task = new SignTask();
            task.setTaskNo(generateTaskNo(contract.getId(), signer.getSignOrder()));
            task.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
            task.setOrgId(orgId);
            task.setContractId(contract.getId());
            task.setSignerId(signer.getId());
            task.setSignOrder(signer.getSignOrder());
            task.setDueAt(signer.getSignDeadline());
            task.setCreatedAt(now);
            task.setUpdatedAt(now);

            if (i == 0) {
                task.setTaskType(ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP);
                task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_PENDING);
                assignSealCustodianIfConfigured(task, signer, orgId);
            } else {
                task.setTaskType(ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN);
                task.setTaskStatus(ContractWorkflowConstants.TASK_STATUS_WAITING);
                task.setAssigneeMemberId(signer.getOrgMemberId());
                task.setAssigneeUserId(signer.getUserId());
            }
            signTaskMapper.insert(task);
        }

        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SEAL);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);

        // Notify all active members holding seal:company_stamp inside this organization
        notifySealHolders(orgId, contract.getId(), contract.getContractNo(), contract.getTitle());
        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));

        return getContractDetail(contractId, operatorUserId);
    }

    /**
     * Revoke an unanchored contract; strictly rejects ON_CHAIN, SIGNED, or FINAL_SIGNED contracts.
     */
    @Transactional(rollbackFor = Exception.class)
    public void revokeContract(Long contractId) {
        Long orgId = OrgContext.requireOrgId();
        LaborContract contract = requireOrgContract(contractId, orgId);
        ContractVersion finalVersion = findFinalVersion(contractId);

        // Enforce strict immutability invariant on finalized or anchored contracts
        signOrderValidator.assertContractMutable(contract, finalVersion);

        // Cancel remaining pending or waiting tasks for this contract
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
        );
        LocalDateTime now = LocalDateTime.now();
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

        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_REVOKED);
        contract.setUpdatedAt(now);
        contractMapper.updateById(contract);
        cacheSupportService.delete(CacheKeyConstants.dashboardSummaryKey(orgId));
    }

    /**
     * Paginate contracts scoped strictly to orgId and restricted to self-contracts without contract:view_all.
     */
    public PageResult<LaborContract> pageContracts(
            String status,
            String keyword,
            long pageNum,
            long pageSize,
            Long currentUserId
    ) {
        Long orgId = OrgContext.requireOrgId();
        LambdaQueryWrapper<LaborContract> wrapper = new LambdaQueryWrapper<LaborContract>()
                .eq(LaborContract::getOrgId, orgId)
                .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .orderByDesc(LaborContract::getCreatedAt);

        if (!canViewAllContracts()) {
            applyParticipantScope(wrapper, currentUserId);
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(LaborContract::getStatus, status.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String term = keyword.trim();
            wrapper.and(w -> w.like(LaborContract::getTitle, term).or().like(LaborContract::getContractNo, term));
        }

        Page<LaborContract> page = contractMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        return PageResult.of(page);
    }

    /**
     * Paginate personal contracts (including historical LEFT access) paired with bound template snapshot metadata.
     */
    public PageResult<ContractHistoryItem> pageMyHistory(
            String status,
            long pageNum,
            long pageSize,
            Long currentUserId
    ) {
        Long orgId = OrgContext.requireOrgId();
        LambdaQueryWrapper<LaborContract> wrapper = new LambdaQueryWrapper<LaborContract>()
                .eq(LaborContract::getOrgId, orgId)
                .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .orderByDesc(LaborContract::getCreatedAt);
        applyParticipantScope(wrapper, currentUserId);

        if (StringUtils.hasText(status)) {
            wrapper.eq(LaborContract::getStatus, status.trim().toUpperCase());
        }

        Page<LaborContract> page = contractMapper.selectPage(PageParamUtils.buildPage(pageNum, pageSize), wrapper);
        List<LaborContract> records = page.getRecords() != null ? page.getRecords() : Collections.emptyList();
        Map<Long, TemplateSnapshotInfo> snapshots = batchLoadTemplateSnapshots(records);

        List<ContractHistoryItem> items = records.stream()
                .map(contract -> ContractHistoryItem.builder()
                        .contract(contract)
                        .templateSnapshot(snapshots.get(contract.getTemplateVersionId()))
                        .build())
                .toList();

        return PageResult.of(page.getCurrent(), page.getSize(), page.getTotal(), items);
    }

    /**
     * List unified contract originals aggregated via batch queries for manager oversight or personal view.
     */
    public List<ContractOriginalSummaryDTO> listContractOriginals(String keyword, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        String trimmedKeyword = StringUtils.hasText(keyword) ? keyword.trim().toLowerCase() : null;

        if (canViewAllContracts()) {
            return buildManagerOriginals(orgId, trimmedKeyword);
        }
        return buildParticipantOriginals(orgId, currentUserId, trimmedKeyword);
    }

    /**
     * List employee contract instances under a specific contract original using batch lookups.
     */
    public List<OriginalParticipantDTO> listOriginalParticipants(Long templateId) {
        Long orgId = OrgContext.requireOrgId();
        ContractTemplate template = templateMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getId, templateId)
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
        );
        if (template == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract original template not found: " + templateId);
        }

        List<LaborContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<LaborContract>()
                        .eq(LaborContract::getOrgId, orgId)
                        .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(LaborContract::getTemplateId, templateId)
                        .orderByDesc(LaborContract::getUpdatedAt)
                        .orderByDesc(LaborContract::getId)
        );
        if (contracts == null || contracts.isEmpty()) {
            return Collections.emptyList();
        }

        // Collect unique foreign keys for zero-N+1 batch loading
        Set<Long> contractIds = new HashSet<>();
        Set<Long> memberIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            contractIds.add(contract.getId());
            if (contract.getEmployeeMemberId() != null) {
                memberIds.add(contract.getEmployeeMemberId());
            }
            if (contract.getEmployeeUserId() != null) {
                userIds.add(contract.getEmployeeUserId());
            }
        }

        Map<Long, OrgMember> memberMap = new HashMap<>();
        Set<Long> deptIds = new HashSet<>();
        if (!memberIds.isEmpty()) {
            List<OrgMember> members = orgMemberMapper.selectList(
                    new LambdaQueryWrapper<OrgMember>()
                            .eq(OrgMember::getOrgId, orgId)
                            .in(OrgMember::getId, memberIds)
            );
            if (members != null) {
                for (OrgMember member : members) {
                    memberMap.put(member.getId(), member);
                    if (member.getDeptId() != null) {
                        deptIds.add(member.getDeptId());
                    }
                    if (member.getUserId() != null) {
                        userIds.add(member.getUserId());
                    }
                }
            }
        }

        Map<Long, SysUser> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            List<SysUser> users = userMapper.selectBatchIds(userIds);
            if (users != null) {
                for (SysUser user : users) {
                    userMap.put(user.getId(), user);
                }
            }
        }

        Map<Long, SysDepartment> deptMap = new HashMap<>();
        if (!deptIds.isEmpty()) {
            List<SysDepartment> departments = departmentMapper.selectList(
                    new LambdaQueryWrapper<SysDepartment>()
                            .eq(SysDepartment::getOrgId, orgId)
                            .in(SysDepartment::getId, deptIds)
            );
            if (departments != null) {
                for (SysDepartment department : departments) {
                    deptMap.put(department.getId(), department);
                }
            }
        }

        // Batch count amendments per contract
        Map<Long, Long> amendmentCounts = new HashMap<>();
        List<ContractAmendment> amendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getOrgId, orgId)
                        .in(ContractAmendment::getContractId, contractIds)
        );
        if (amendments != null) {
            for (ContractAmendment amendment : amendments) {
                amendmentCounts.merge(amendment.getContractId(), 1L, Long::sum);
            }
        }

        // Batch load pending sign tasks ordered so active action task is selected consistently
        Map<Long, SignTask> pendingTaskMap = new HashMap<>();
        List<SignTask> pendingTasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .in(SignTask::getContractId, contractIds)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .orderByAsc(SignTask::getSignOrder)
                        .orderByDesc(SignTask::getId)
        );
        if (pendingTasks != null) {
            for (SignTask task : pendingTasks) {
                pendingTaskMap.putIfAbsent(task.getContractId(), task);
            }
        }

        // Fallback employee display names from contract_signer for unclaimed invite contracts
        Set<Long> missingNameContractIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            Long effectiveUserId = resolveParticipantUserId(contract, memberMap);
            SysUser user = effectiveUserId != null ? userMap.get(effectiveUserId) : null;
            if (user == null || !StringUtils.hasText(user.getRealName())) {
                missingNameContractIds.add(contract.getId());
            }
        }
        Map<Long, String> fallbackSignerNames = new HashMap<>();
        if (!missingNameContractIds.isEmpty()) {
            List<ContractSigner> employeeSigners = signerMapper.selectList(
                    new LambdaQueryWrapper<ContractSigner>()
                            .in(ContractSigner::getContractId, missingNameContractIds)
                            .eq(ContractSigner::getSignerRole, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE)
                            .orderByAsc(ContractSigner::getSignOrder)
            );
            if (employeeSigners != null) {
                for (ContractSigner signer : employeeSigners) {
                    if (StringUtils.hasText(signer.getSignerName())) {
                        fallbackSignerNames.putIfAbsent(signer.getContractId(), signer.getSignerName());
                    }
                }
            }
        }

        List<OriginalParticipantDTO> result = new ArrayList<>(contracts.size());
        for (LaborContract contract : contracts) {
            OrgMember member = contract.getEmployeeMemberId() != null
                    ? memberMap.get(contract.getEmployeeMemberId())
                    : null;
            Long effectiveUserId = resolveParticipantUserId(contract, memberMap);
            SysUser user = effectiveUserId != null ? userMap.get(effectiveUserId) : null;
            SysDepartment dept = (member != null && member.getDeptId() != null)
                    ? deptMap.get(member.getDeptId())
                    : null;
            SignTask pendingTask = pendingTaskMap.get(contract.getId());

            String employeeName = null;
            if (user != null && StringUtils.hasText(user.getRealName())) {
                employeeName = user.getRealName();
            } else if (fallbackSignerNames.containsKey(contract.getId())) {
                employeeName = fallbackSignerNames.get(contract.getId());
            } else if (user != null) {
                employeeName = user.getUsername();
            }

            result.add(OriginalParticipantDTO.builder()
                    .contractId(contract.getId())
                    .contractNo(contract.getContractNo())
                    .title(contract.getTitle())
                    .contractType(contract.getContractType())
                    .employeeMemberId(contract.getEmployeeMemberId())
                    .employeeUserId(effectiveUserId)
                    .employeeName(employeeName)
                    .employeeUsername(user != null ? user.getUsername() : null)
                    .employeeAvatarUrl(resolveAvatarUrl(user))
                    .employeeNo(member != null ? member.getEmployeeNo() : null)
                    .deptName(dept != null ? dept.getDeptName() : null)
                    .status(contract.getStatus())
                    .chainStatus(contract.getChainStatus())
                    .currentVersionNo(contract.getCurrentVersionNo())
                    .effectiveVersionId(contract.getEffectiveVersionId())
                    .finalFileHash(contract.getFinalFileHash())
                    .amendmentCount(amendmentCounts.getOrDefault(contract.getId(), 0L))
                    .pendingTaskId(pendingTask != null ? pendingTask.getId() : null)
                    .pendingTaskType(pendingTask != null ? pendingTask.getTaskType() : null)
                    .updatedAt(contract.getUpdatedAt())
                    .createdAt(contract.getCreatedAt())
                    .build());
        }
        return result;
    }

    /**
     * Paginate deduplicated signer-template pairs aggregated across all matching contracts in the active organization.
     */
    public PageResult<ContractSignerPairDTO> listSignerPairs(
            String keyword,
            String status,
            Long templateId,
            Long currentUserId,
            long pageNum,
            long pageSize
    ) {
        Long orgId = OrgContext.requireOrgId();
        Page<ContractSignerPairDTO> pageSpec = PageParamUtils.buildPage(pageNum, pageSize);
        long safePageNum = pageSpec.getCurrent();
        long safePageSize = pageSpec.getSize();

        // Build strictly tenant-scoped query ordered so the first seen contract per pair is latest
        LambdaQueryWrapper<LaborContract> wrapper = new LambdaQueryWrapper<LaborContract>()
                .eq(LaborContract::getOrgId, orgId)
                .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .eq(LaborContract::getDeleted, 0)
                .orderByDesc(LaborContract::getUpdatedAt)
                .orderByDesc(LaborContract::getId);

        if (!canViewAllContracts()) {
            applyParticipantScope(wrapper, currentUserId);
        }
        if (templateId != null) {
            wrapper.eq(LaborContract::getTemplateId, templateId);
        }

        List<LaborContract> contracts = contractMapper.selectList(wrapper);
        if (contracts == null || contracts.isEmpty()) {
            return PageResult.of(safePageNum, safePageSize, 0L, Collections.emptyList());
        }

        // Collect unique foreign keys for zero-N+1 batch loading
        Set<Long> contractIds = new HashSet<>();
        Set<Long> memberIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> templateIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            contractIds.add(contract.getId());
            if (contract.getEmployeeMemberId() != null) {
                memberIds.add(contract.getEmployeeMemberId());
            }
            if (contract.getEmployeeUserId() != null) {
                userIds.add(contract.getEmployeeUserId());
            }
            if (contract.getTemplateId() != null) {
                templateIds.add(contract.getTemplateId());
            }
        }

        Map<Long, OrgMember> memberMap = new HashMap<>();
        Set<Long> deptIds = new HashSet<>();
        if (!memberIds.isEmpty()) {
            List<OrgMember> members = orgMemberMapper.selectList(
                    new LambdaQueryWrapper<OrgMember>()
                            .eq(OrgMember::getOrgId, orgId)
                            .in(OrgMember::getId, memberIds)
            );
            if (members != null) {
                for (OrgMember member : members) {
                    memberMap.put(member.getId(), member);
                    if (member.getDeptId() != null) {
                        deptIds.add(member.getDeptId());
                    }
                    if (member.getUserId() != null) {
                        userIds.add(member.getUserId());
                    }
                }
            }
        }

        Map<Long, SysUser> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            List<SysUser> users = userMapper.selectBatchIds(userIds);
            if (users != null) {
                for (SysUser user : users) {
                    userMap.put(user.getId(), user);
                }
            }
        }

        Map<Long, SysDepartment> deptMap = new HashMap<>();
        if (!deptIds.isEmpty()) {
            List<SysDepartment> departments = departmentMapper.selectList(
                    new LambdaQueryWrapper<SysDepartment>()
                            .eq(SysDepartment::getOrgId, orgId)
                            .in(SysDepartment::getId, deptIds)
            );
            if (departments != null) {
                for (SysDepartment department : departments) {
                    deptMap.put(department.getId(), department);
                }
            }
        }

        Map<Long, ContractTemplate> templateMap = new HashMap<>();
        if (!templateIds.isEmpty()) {
            List<ContractTemplate> templates = templateMapper.selectList(
                    new LambdaQueryWrapper<ContractTemplate>()
                            .eq(ContractTemplate::getOrgId, orgId)
                            .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                            .in(ContractTemplate::getId, templateIds)
            );
            if (templates != null) {
                for (ContractTemplate template : templates) {
                    templateMap.put(template.getId(), template);
                }
            }
        }

        // Batch count amendments per contract
        Map<Long, Long> amendmentCounts = new HashMap<>();
        List<ContractAmendment> amendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getOrgId, orgId)
                        .in(ContractAmendment::getContractId, contractIds)
        );
        if (amendments != null) {
            for (ContractAmendment amendment : amendments) {
                amendmentCounts.merge(amendment.getContractId(), 1L, Long::sum);
            }
        }

        // Batch load pending sign tasks ordered so active action task is selected consistently
        Map<Long, SignTask> pendingTaskMap = new HashMap<>();
        List<SignTask> pendingTasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .in(SignTask::getContractId, contractIds)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .orderByAsc(SignTask::getSignOrder)
                        .orderByDesc(SignTask::getId)
        );
        if (pendingTasks != null) {
            for (SignTask task : pendingTasks) {
                pendingTaskMap.putIfAbsent(task.getContractId(), task);
            }
        }

        // Fallback employee display names from contract_signer for unclaimed invite contracts
        Set<Long> missingNameContractIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            Long effectiveUserId = resolveParticipantUserId(contract, memberMap);
            SysUser user = effectiveUserId != null ? userMap.get(effectiveUserId) : null;
            if (user == null || !StringUtils.hasText(user.getRealName())) {
                missingNameContractIds.add(contract.getId());
            }
        }
        Map<Long, String> fallbackSignerNames = new HashMap<>();
        if (!missingNameContractIds.isEmpty()) {
            List<ContractSigner> employeeSigners = signerMapper.selectList(
                    new LambdaQueryWrapper<ContractSigner>()
                            .in(ContractSigner::getContractId, missingNameContractIds)
                            .eq(ContractSigner::getSignerRole, ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE)
                            .orderByAsc(ContractSigner::getSignOrder)
            );
            if (employeeSigners != null) {
                for (ContractSigner signer : employeeSigners) {
                    if (StringUtils.hasText(signer.getSignerName())) {
                        fallbackSignerNames.putIfAbsent(signer.getContractId(), signer.getSignerName());
                    }
                }
            }
        }

        // Deduplicate contracts into one bucket per (employeeKey, templateKey) preserving latest-first order
        Map<String, SignerPairAccumulator> pairBuckets = new LinkedHashMap<>();
        for (LaborContract contract : contracts) {
            OrgMember member = contract.getEmployeeMemberId() != null
                    ? memberMap.get(contract.getEmployeeMemberId())
                    : null;
            Long effectiveUserId = resolveParticipantUserId(contract, memberMap);
            String employeeKey = effectiveUserId != null
                    ? "u:" + effectiveUserId
                    : (contract.getEmployeeMemberId() != null
                    ? "m:" + contract.getEmployeeMemberId()
                    : "c:" + contract.getId());
            String templateKey = contract.getTemplateId() != null
                    ? "t:" + contract.getTemplateId()
                    : "c:" + contract.getId();
            String pairKey = employeeKey + "|" + templateKey;

            SignerPairAccumulator bucket = pairBuckets.get(pairKey);
            if (bucket == null) {
                SysUser user = effectiveUserId != null ? userMap.get(effectiveUserId) : null;
                SysDepartment dept = (member != null && member.getDeptId() != null)
                        ? deptMap.get(member.getDeptId())
                        : null;
                ContractTemplate template = contract.getTemplateId() != null
                        ? templateMap.get(contract.getTemplateId())
                        : null;
                String employeeName = resolveEmployeeDisplayName(user, fallbackSignerNames.get(contract.getId()));

                bucket = new SignerPairAccumulator(
                        contract,
                        template,
                        member,
                        effectiveUserId,
                        employeeName,
                        user != null ? user.getUsername() : null,
                        resolveAvatarUrl(user),
                        dept != null ? dept.getDeptName() : null
                );
                pairBuckets.put(pairKey, bucket);
            }

            bucket.contractCount++;
            bucket.amendmentCount += amendmentCounts.getOrDefault(contract.getId(), 0L);

            SignTask contractPendingTask = pendingTaskMap.get(contract.getId());
            if (bucket.pendingTask == null && contractPendingTask != null) {
                bucket.pendingTask = contractPendingTask;
            }
        }

        // Filter deduplicated signer-template pairs by status and keyword
        String normalizedStatus = StringUtils.hasText(status) ? status.trim() : null;
        String lowercaseKeyword = StringUtils.hasText(keyword) ? keyword.trim().toLowerCase() : null;
        List<ContractSignerPairDTO> filtered = new ArrayList<>(pairBuckets.size());
        for (SignerPairAccumulator bucket : pairBuckets.values()) {
            ContractSignerPairDTO dto = bucket.toDTO();
            if (!matchesSignerPairStatus(dto, normalizedStatus)) {
                continue;
            }
            if (!matchesSignerPairKeyword(dto, lowercaseKeyword)) {
                continue;
            }
            filtered.add(dto);
        }

        // Paginate filtered pairs cleanly in memory with overflow protection
        long total = filtered.size();
        if (safePageNum - 1L > Long.MAX_VALUE / safePageSize) {
            return PageResult.of(safePageNum, safePageSize, total, Collections.emptyList());
        }
        long startIndex = (safePageNum - 1L) * safePageSize;
        if (startIndex >= total) {
            return PageResult.of(safePageNum, safePageSize, total, Collections.emptyList());
        }
        int fromIndex = (int) startIndex;
        int toIndex = (int) Math.min(total, startIndex + safePageSize);
        return PageResult.of(safePageNum, safePageSize, total, new ArrayList<>(filtered.subList(fromIndex, toIndex)));
    }

    /**
     * Fetch full contract aggregate enforcing tenant isolation and participant-only access.
     */
    public ContractDetailResponse getContractDetail(Long contractId, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        LaborContract contract = requireReadableContract(contractId, orgId, currentUserId);

        List<ContractSigner> signers = loadSigners(contractId);
        List<ContractVersion> versions = loadVersions(contractId);
        List<ContractAmendment> amendments = loadAmendments(contractId, orgId);
        List<SignTask> tasks = loadTasks(contractId, orgId);
        BlockchainRecord blockchainRecord = blockchainRecordMapper.selectOne(
                new LambdaQueryWrapper<BlockchainRecord>()
                        .eq(BlockchainRecord::getContractId, contractId)
                        .orderByDesc(BlockchainRecord::getCreatedAt)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        TemplateSnapshotInfo snapshot = buildTemplateSnapshot(contract.getTemplateVersionId());

        return ContractDetailResponse.builder()
                .contract(contract)
                .templateSnapshot(snapshot)
                .signers(signers)
                .versions(versions)
                .amendments(amendments)
                .tasks(tasks)
                .blockchainRecord(blockchainRecord)
                .build();
    }

    /**
     * Fetch full version lineage, amendments, bound template snapshot, and on-chain evidence history.
     */
    public ContractTimelineResponse getContractTimeline(Long contractId, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        LaborContract contract = requireReadableContract(contractId, orgId, currentUserId);

        List<BlockchainRecord> chainHistory = blockchainEvidenceService.getContractChainHistory(contractId);
        return ContractTimelineResponse.builder()
                .contract(contract)
                .templateSnapshot(buildTemplateSnapshot(contract.getTemplateVersionId()))
                .versions(loadVersions(contractId))
                .amendments(loadAmendments(contractId, orgId))
                .chainHistory(chainHistory != null ? chainHistory : Collections.emptyList())
                .signers(loadSigners(contractId))
                .tasks(loadTasks(contractId, orgId))
                .build();
    }

    /**
     * List all immutable versions associated with a readable contract.
     */
    public List<ContractVersion> listVersions(Long contractId, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        requireReadableContract(contractId, orgId, currentUserId);
        return loadVersions(contractId);
    }

    /**
     * Read persisted PDF bytes for a specific version of a readable contract.
     */
    public byte[] downloadVersionPdf(Long contractId, Integer versionNo, Long currentUserId) {
        Long orgId = OrgContext.requireOrgId();
        requireReadableContract(contractId, orgId, currentUserId);

        ContractVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .eq(ContractVersion::getVersionNo, versionNo)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract version not found");
        }
        return storageService.readVersionPdf(version.getFilePath());
    }

    /**
     * Load a contract strictly scoped to orgId or throw NOT_FOUND.
     */
    public LaborContract requireOrgContract(Long contractId, Long orgId) {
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
     * Load a contract strictly scoped to orgId and verify caller visibility (view_all or participant).
     */
    public LaborContract requireReadableContract(Long contractId, Long orgId, Long currentUserId) {
        LaborContract contract = requireOrgContract(contractId, orgId);
        if (canViewAllContracts()) {
            return contract;
        }
        if (currentUserId != null && Objects.equals(contract.getEmployeeUserId(), currentUserId)) {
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
        throw new BusinessException(ResultCode.FORBIDDEN, "You are not permitted to access this labor contract");
    }

    /**
     * Determine whether the caller holds active contract:view_all authority inside the organization.
     */
    private boolean canViewAllContracts() {
        return OrgContext.isActiveMember()
                && OrgContext.hasPermission(PermissionConstants.CONTRACT_VIEW_ALL);
    }

    /**
     * Restrict query results to contracts where the user is employee_user_id or appears in contract_signer.
     */
    private void applyParticipantScope(LambdaQueryWrapper<LaborContract> wrapper, Long currentUserId) {
        wrapper.and(w -> w
                .eq(LaborContract::getEmployeeUserId, currentUserId)
                .or()
                .apply(
                        "EXISTS (SELECT 1 FROM contract_signer cs WHERE cs.contract_id = labor_contract.id AND cs.user_id = {0})",
                        currentUserId
                )
        );
    }

    /**
     * Load and verify a template version is PUBLISHED, CONFIRMED on chain, and belongs to orgId.
     */
    private ContractTemplateVersion requirePublishedTemplateVersion(Long templateVersionId, Long orgId) {
        ContractTemplateVersion version = templateVersionMapper.selectOne(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getId, templateVersionId)
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
        );
        if (version == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Template version not found in organization");
        }
        if (!ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED.equals(version.getPublishStatus())
                || !ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(version.getChainStatus())) {
            throw new BusinessException(
                    ResultCode.CONFLICT,
                    "Contract must reference a PUBLISHED and chain-CONFIRMED template version"
            );
        }
        return version;
    }

    /**
     * Validate that an electronic seal exists, is enabled, and belongs strictly to orgId.
     */
    private OrgSeal requireOrgSeal(Long sealId, Long orgId) {
        OrgSeal seal = orgSealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, sealId)
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(OrgSeal::getOrgId, orgId)
        );
        if (seal == null || !Objects.equals(CommonConstants.STATUS_ENABLED, seal.getStatus())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Active organization seal not found: " + sealId);
        }
        return seal;
    }

    /**
     * Create one draft labor contract, immutable v1 PDF, and ordered signer rows.
     */
    private LaborContract persistSingleContract(
            Long orgId,
            Long initiatorMemberId,
            Long initiatorUserId,
            ContractTemplate template,
            ContractTemplateVersion templateVersion,
            Long batchId,
            String title,
            String contractType,
            LocalDate effectiveDate,
            LocalDate expireDate,
            String remark,
            String renderedBody,
            List<ContractSignerItem> signers
    ) {
        LocalDateTime now = LocalDateTime.now();
        String contractNo = generateNo(CommonConstants.CONTRACT_NO_PREFIX, now);

        ContractSignerItem employeeItem = signers.stream()
                .filter(s -> ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE.equals(s.getSignerRole()))
                .findFirst()
                .orElse(null);

        LaborContract contract = new LaborContract();
        contract.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        contract.setOrgId(orgId);
        contract.setContractNo(contractNo);
        contract.setTitle(title.trim());
        contract.setTemplateId(templateVersion.getTemplateId());
        contract.setTemplateVersionId(templateVersion.getId());
        contract.setTemplateVersionHash(templateVersion.getTemplateFileHash());
        contract.setSignFieldsJson(templateVersion.getSignFieldsJson());
        contract.setBatchId(batchId);
        contract.setInitiatorMemberId(initiatorMemberId);
        contract.setInitiatorId(initiatorUserId);
        if (employeeItem != null) {
            contract.setEmployeeMemberId(employeeItem.getOrgMemberId());
            contract.setEmployeeUserId(employeeItem.getUserId());
        }
        contract.setContractType(
                StringUtils.hasText(contractType)
                        ? contractType.trim()
                        : ContractWorkflowConstants.DEFAULT_CONTRACT_TYPE
        );
        contract.setStatus(ContractWorkflowConstants.CONTRACT_STATUS_DRAFT);
        contract.setCurrentVersionNo(CommonConstants.INITIAL_VERSION_NO);
        contract.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        contract.setEffectiveDate(effectiveDate);
        contract.setExpireDate(expireDate);
        contract.setRemark(remark);
        contract.setCreatedAt(now);
        contract.setUpdatedAt(now);
        contract.setDeleted(CommonConstants.DELETED_NO);
        contractMapper.insert(contract);

        // Copy uploaded template PDF verbatim for FILE templates; render text PDF for legacy HTML templates
        byte[] pdfBytes;
        if (ContractWorkflowConstants.TEMPLATE_SOURCE_FILE.equals(templateVersion.getSourceType())
                && StringUtils.hasText(templateVersion.getTemplateFilePath())) {
            pdfBytes = storageService.readVersionPdf(templateVersion.getTemplateFilePath());
        } else {
            String tplRef = (template != null ? template.getTemplateCode() : "TPL")
                    + " v" + templateVersion.getVersionNo()
                    + " [" + (templateVersion.getTemplateFileHash() != null ? templateVersion.getTemplateFileHash() : "") + "]";
            pdfBytes = pdfStampService.generateDraftPdf(contractNo, contract.getTitle(), renderedBody, tplRef);
        }
        String persistedRef = storageService.writeContractPdfRef(
                contractNo,
                CommonConstants.INITIAL_VERSION_NO,
                pdfBytes
        );
        String draftHash = Sha256Utils.sha256Hex(pdfBytes);

        ContractVersion initialVersion = new ContractVersion();
        initialVersion.setContractId(contract.getId());
        initialVersion.setVersionNo(CommonConstants.INITIAL_VERSION_NO);
        initialVersion.setVersionType(ContractWorkflowConstants.VERSION_TYPE_ORIGINAL);
        initialVersion.setVersionStage(ContractWorkflowConstants.VERSION_STAGE_DRAFT);
        initialVersion.setTemplateVersionHash(templateVersion.getTemplateFileHash());
        initialVersion.setFileName(storageService.extractFileName(persistedRef));
        initialVersion.setFilePath(persistedRef);
        initialVersion.setFileSize((long) pdfBytes.length);
        initialVersion.setFileHash(draftHash);
        initialVersion.setIsFinal(CommonConstants.FLAG_NO);
        initialVersion.setChainStatus(ContractWorkflowConstants.CHAIN_STATUS_NONE);
        initialVersion.setCreatedBy(initiatorUserId);
        initialVersion.setCreatedAt(now);
        versionMapper.insert(initialVersion);

        persistOrderedSigners(contract.getId(), signers, now);
        return contract;
    }

    /**
     * Normalize request signers or construct default EMPLOYER -> EMPLOYEE slots enforcing seal-first ordering.
     */
    private List<ContractSignerItem> normalizeAndValidateSigners(ContractCreateRequest request, Long orgId) {
        List<ContractSignerItem> items;
        if (request.getSigners() == null || request.getSigners().isEmpty()) {
            if (!StringUtils.hasText(request.getEmployeeName())) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Either signers or employeeName is required");
            }
            Long empMemberId = resolveOrgMemberId(orgId, request.getEmployeeMemberId(), request.getEmployeeUserId());
            items = buildSealFirstSigners(
                    request.getSealId(),
                    empMemberId,
                    request.getEmployeeUserId(),
                    request.getEmployeeName(),
                    request.getEmployeePhone(),
                    null
            );
        } else {
            items = request.getSigners().stream()
                    .sorted(Comparator.comparingInt(ContractSignerItem::getSignOrder))
                    .toList();
            validateSignerOrders(items);
            for (ContractSignerItem item : items) {
                item.setSignerRole(item.getSignerRole().trim().toUpperCase());
                if (item.getSealId() != null) {
                    requireOrgSeal(item.getSealId(), orgId);
                }
                if (item.getOrgMemberId() != null) {
                    validateOrgMemberOwnership(orgId, item.getOrgMemberId());
                } else if (item.getUserId() != null) {
                    item.setOrgMemberId(resolveOrgMemberId(orgId, null, item.getUserId()));
                }
            }
        }

        if (!ContractWorkflowConstants.SIGNER_ROLE_EMPLOYER.equals(items.get(0).getSignerRole())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Enterprise-seal-first order requires signOrder #1 to have role EMPLOYER"
            );
        }
        return items;
    }

    /**
     * Build standard 2-step signer list: EMPLOYER seal at order 1, EMPLOYEE sign at order 2.
     */
    private List<ContractSignerItem> buildSealFirstSigners(
            Long sealId,
            Long employeeMemberId,
            Long employeeUserId,
            String employeeName,
            String employeePhone,
            LocalDateTime signDeadline
    ) {
        ContractSignerItem employer = new ContractSignerItem();
        employer.setSealId(sealId);
        employer.setSignerRole(ContractWorkflowConstants.SIGNER_ROLE_EMPLOYER);
        employer.setSignerName("Enterprise Official Seal");
        employer.setSignOrder(1);
        employer.setSignDeadline(signDeadline);

        ContractSignerItem employee = new ContractSignerItem();
        employee.setOrgMemberId(employeeMemberId);
        employee.setUserId(employeeUserId);
        employee.setSignerRole(ContractWorkflowConstants.SIGNER_ROLE_EMPLOYEE);
        employee.setSignerName(employeeName.trim());
        employee.setSignerPhone(employeePhone);
        employee.setSignOrder(2);
        employee.setSignDeadline(signDeadline);

        return List.of(employer, employee);
    }

    /**
     * Render personalized contract body from template HTML and variable substitutions.
     */
    private String buildContractBody(
            ContractTemplateVersion templateVersion,
            Map<String, Object> variables,
            String fallbackSummary
    ) {
        String rendered = pdfStampService.renderTemplateHtml(templateVersion.getContentHtml(), variables);
        if (StringUtils.hasText(fallbackSummary)) {
            return rendered + "\n\n" + fallbackSummary.trim();
        }
        return rendered;
    }

    /**
     * Validate org membership ownership if provided, or resolve memberId from (orgId, userId).
     */
    private Long resolveOrgMemberId(Long orgId, Long explicitMemberId, Long userId) {
        if (explicitMemberId != null) {
            validateOrgMemberOwnership(orgId, explicitMemberId);
            return explicitMemberId;
        }
        if (userId == null) {
            return null;
        }
        OrgMember member = orgMemberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, orgId)
                        .eq(OrgMember::getUserId, userId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        return member != null ? member.getId() : null;
    }

    /**
     * Ensure the referenced org_member record belongs strictly to orgId.
     */
    private void validateOrgMemberOwnership(Long orgId, Long memberId) {
        OrgMember member = orgMemberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getId, memberId)
                        .eq(OrgMember::getOrgId, orgId)
        );
        if (member == null) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Referenced member does not belong to active organization");
        }
    }

    /**
     * Assign seal custodian to order-1 SEAL_STAMP task if explicitly bound on the configured seal.
     */
    private void assignSealCustodianIfConfigured(SignTask task, ContractSigner employerSigner, Long orgId) {
        if (employerSigner.getSealId() == null) {
            return;
        }
        OrgSeal seal = orgSealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, employerSigner.getSealId())
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(OrgSeal::getOrgId, orgId)
        );
        if (seal == null || seal.getCustodianMemberId() == null) {
            return;
        }
        OrgMember custodian = orgMemberMapper.selectById(seal.getCustodianMemberId());
        if (custodian != null && ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(custodian.getMemberStatus())) {
            task.setAssigneeMemberId(custodian.getId());
            task.setAssigneeUserId(custodian.getUserId());
        }
    }

    /**
     * Notify active members holding seal:company_stamp permission in the organization.
     */
    private void notifySealHolders(Long orgId, Long contractId, String contractNo, String title) {
        List<Long> recipientIds = signTaskMapper.findActiveUserIdsByPermission(
                orgId,
                PermissionConstants.SEAL_COMPANY_STAMP
        );
        if (recipientIds == null || recipientIds.isEmpty()) {
            return;
        }
        String orgName = resolveOrgName(orgId);
        String targetPath = "/contracts/detail/" + contractId;
        String contractLabel = StringUtils.hasText(title)
                ? "《" + title + "》（" + contractNo + "）"
                : "（" + contractNo + "）";
        for (Long userId : recipientIds) {
            notificationService.sendAsync(
                    userId,
                    orgId,
                    orgName,
                    ContractWorkflowConstants.NOTIFY_BIZ_SEAL_PENDING,
                    contractId,
                    targetPath,
                    "合同待企业盖章",
                    "合同" + contractLabel + "已发起，请核对内容与盖章位置后完成企业盖章。"
            );
        }
    }

    /**
     * Build manager oversight summaries covering all organization contract templates and aggregate metrics.
     */
    private List<ContractOriginalSummaryDTO> buildManagerOriginals(Long orgId, String trimmedKeyword) {
        List<ContractTemplate> templates = templateMapper.selectList(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
                        .orderByDesc(ContractTemplate::getUpdatedAt)
                        .orderByDesc(ContractTemplate::getId)
        );
        if (templates == null || templates.isEmpty()) {
            return Collections.emptyList();
        }

        List<ContractTemplate> filteredTemplates = new ArrayList<>();
        for (ContractTemplate template : templates) {
            if (matchesTemplateKeyword(template, trimmedKeyword)) {
                filteredTemplates.add(template);
            }
        }
        if (filteredTemplates.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> templateIds = new HashSet<>();
        for (ContractTemplate template : filteredTemplates) {
            templateIds.add(template.getId());
        }

        // Batch load template versions to derive latest and published pointers
        List<ContractTemplateVersion> versions = templateVersionMapper.selectList(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
                        .in(ContractTemplateVersion::getTemplateId, templateIds)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
                        .orderByDesc(ContractTemplateVersion::getId)
        );
        Map<Long, ContractTemplateVersion> latestVersionMap = new HashMap<>();
        Map<Long, ContractTemplateVersion> latestPublishedMap = new HashMap<>();
        if (versions != null) {
            for (ContractTemplateVersion version : versions) {
                latestVersionMap.putIfAbsent(version.getTemplateId(), version);
                if (ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED.equals(version.getPublishStatus())) {
                    latestPublishedMap.putIfAbsent(version.getTemplateId(), version);
                }
            }
        }

        // Batch load all contracts tied to the filtered originals
        List<LaborContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<LaborContract>()
                        .eq(LaborContract::getOrgId, orgId)
                        .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .in(LaborContract::getTemplateId, templateIds)
        );
        Map<Long, List<LaborContract>> contractsByTemplate = new HashMap<>();
        Map<Long, Long> contractToTemplate = new HashMap<>();
        Set<Long> contractIds = new HashSet<>();
        if (contracts != null) {
            for (LaborContract contract : contracts) {
                contractsByTemplate
                        .computeIfAbsent(contract.getTemplateId(), key -> new ArrayList<>())
                        .add(contract);
                contractToTemplate.put(contract.getId(), contract.getTemplateId());
                contractIds.add(contract.getId());
            }
        }

        // Batch load active pending amendments across all contracts of the filtered originals
        Map<Long, Long> pendingAmendmentsByTemplate = new HashMap<>();
        Map<Long, LocalDateTime> latestAmendmentAtByTemplate = new HashMap<>();
        if (!contractIds.isEmpty()) {
            List<ContractAmendment> pendingAmendments = amendmentMapper.selectList(
                    new LambdaQueryWrapper<ContractAmendment>()
                            .eq(ContractAmendment::getOrgId, orgId)
                            .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                            .in(ContractAmendment::getContractId, contractIds)
                            .in(
                                    ContractAmendment::getDecision,
                                    List.of(
                                            ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_SEAL,
                                            ContractWorkflowConstants.AMENDMENT_DECISION_PENDING_EMPLOYEE
                                    )
                            )
            );
            if (pendingAmendments != null) {
                for (ContractAmendment amendment : pendingAmendments) {
                    Long templateId = contractToTemplate.get(amendment.getContractId());
                    if (templateId == null) {
                        continue;
                    }
                    pendingAmendmentsByTemplate.merge(templateId, 1L, Long::sum);
                    LocalDateTime amendTime = amendment.getUpdatedAt() != null
                            ? amendment.getUpdatedAt()
                            : amendment.getCreatedAt();
                    latestAmendmentAtByTemplate.merge(templateId, amendTime, this::maxTime);
                }
            }
        }

        List<ContractOriginalSummaryDTO> summaries = new ArrayList<>(filteredTemplates.size());
        for (ContractTemplate template : filteredTemplates) {
            Long templateId = template.getId();
            ContractTemplateVersion latestVersion = latestVersionMap.get(templateId);
            ContractTemplateVersion publishedVersion = latestPublishedMap.get(templateId);
            ContractTemplateVersion displayVersion = publishedVersion != null ? publishedVersion : latestVersion;

            List<LaborContract> templateContracts = contractsByTemplate.getOrDefault(
                    templateId,
                    Collections.emptyList()
            );
            Set<String> signedMembers = new HashSet<>();
            long pendingSealCount = 0L;
            long pendingSignCount = 0L;
            LocalDateTime latestActivityAt = maxTime(template.getUpdatedAt(), template.getCreatedAt());
            if (latestVersion != null) {
                latestActivityAt = maxTime(
                        latestActivityAt,
                        latestVersion.getPublishedAt() != null
                                ? latestVersion.getPublishedAt()
                                : latestVersion.getCreatedAt()
                );
            }

            for (LaborContract contract : templateContracts) {
                String status = contract.getStatus();
                if (ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(status)
                        || ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(status)) {
                    signedMembers.add(buildSignedMemberKey(contract));
                } else if (ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SEAL.equals(status)) {
                    pendingSealCount++;
                } else if (ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SIGN.equals(status)
                        || ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN.equals(status)
                        || ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED.equals(status)) {
                    pendingSignCount++;
                }
                latestActivityAt = maxTime(
                        latestActivityAt,
                        contract.getUpdatedAt() != null ? contract.getUpdatedAt() : contract.getCreatedAt()
                );
            }
            latestActivityAt = maxTime(latestActivityAt, latestAmendmentAtByTemplate.get(templateId));

            summaries.add(ContractOriginalSummaryDTO.builder()
                    .templateId(templateId)
                    .templateCode(template.getTemplateCode())
                    .templateName(template.getTemplateName())
                    .category(template.getCategory())
                    .status(template.getStatus())
                    .sourceType(displayVersion != null ? displayVersion.getSourceType() : null)
                    .latestVersionNo(latestVersion != null ? latestVersion.getVersionNo() : template.getLatestVersionNo())
                    .latestPublishedVersionId(publishedVersion != null ? publishedVersion.getId() : null)
                    .latestPublishedVersionNo(publishedVersion != null ? publishedVersion.getVersionNo() : null)
                    .latestPublishedHash(publishedVersion != null ? publishedVersion.getTemplateFileHash() : null)
                    .signFieldCount(countSignFields(displayVersion != null ? displayVersion.getSignFieldsJson() : null))
                    .managerView(true)
                    .totalContracts((long) templateContracts.size())
                    .signedMemberCount((long) signedMembers.size())
                    .pendingSealCount(pendingSealCount)
                    .pendingSignCount(pendingSignCount)
                    .pendingAmendmentCount(pendingAmendmentsByTemplate.getOrDefault(templateId, 0L))
                    .latestActivityAt(latestActivityAt)
                    .build());
        }

        summaries.sort(Comparator
                .comparing(ContractOriginalSummaryDTO::getLatestActivityAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ContractOriginalSummaryDTO::getTemplateId, Comparator.nullsLast(Comparator.reverseOrder())));
        return summaries;
    }

    /**
     * Build personal contract original summaries scoped strictly to contracts involving the current user.
     */
    private List<ContractOriginalSummaryDTO> buildParticipantOriginals(
            Long orgId,
            Long currentUserId,
            String trimmedKeyword
    ) {
        LambdaQueryWrapper<LaborContract> wrapper = new LambdaQueryWrapper<LaborContract>()
                .eq(LaborContract::getOrgId, orgId)
                .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                .isNotNull(LaborContract::getTemplateId)
                .orderByDesc(LaborContract::getUpdatedAt)
                .orderByDesc(LaborContract::getId);
        applyParticipantScope(wrapper, currentUserId);

        List<LaborContract> myContracts = contractMapper.selectList(wrapper);
        if (myContracts == null || myContracts.isEmpty()) {
            return Collections.emptyList();
        }

        // Retain caller's latest contract per distinct templateId
        Map<Long, LaborContract> latestContractByTemplate = new HashMap<>();
        Set<Long> templateIds = new HashSet<>();
        Set<Long> myContractIds = new HashSet<>();
        for (LaborContract contract : myContracts) {
            templateIds.add(contract.getTemplateId());
            myContractIds.add(contract.getId());
            latestContractByTemplate.putIfAbsent(contract.getTemplateId(), contract);
        }

        List<ContractTemplate> templates = templateMapper.selectList(
                new LambdaQueryWrapper<ContractTemplate>()
                        .eq(ContractTemplate::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplate::getOrgId, orgId)
                        .in(ContractTemplate::getId, templateIds)
        );
        if (templates == null || templates.isEmpty()) {
            return Collections.emptyList();
        }

        // Batch load only published versions so unpublished draft templates never leak to employees
        List<ContractTemplateVersion> publishedVersions = templateVersionMapper.selectList(
                new LambdaQueryWrapper<ContractTemplateVersion>()
                        .eq(ContractTemplateVersion::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .eq(ContractTemplateVersion::getOrgId, orgId)
                        .in(ContractTemplateVersion::getTemplateId, templateIds)
                        .eq(ContractTemplateVersion::getPublishStatus, ContractWorkflowConstants.TEMPLATE_PUBLISH_PUBLISHED)
                        .orderByDesc(ContractTemplateVersion::getVersionNo)
                        .orderByDesc(ContractTemplateVersion::getId)
        );
        Map<Long, ContractTemplateVersion> latestPublishedMap = new HashMap<>();
        if (publishedVersions != null) {
            for (ContractTemplateVersion version : publishedVersions) {
                latestPublishedMap.putIfAbsent(version.getTemplateId(), version);
            }
        }

        // Batch load caller's own PENDING tasks across participating contracts
        Map<Long, SignTask> myPendingTaskByContract = new HashMap<>();
        List<SignTask> pendingTasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .in(SignTask::getContractId, myContractIds)
                        .eq(SignTask::getAssigneeUserId, currentUserId)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .orderByDesc(SignTask::getUpdatedAt)
                        .orderByDesc(SignTask::getId)
        );
        if (pendingTasks != null) {
            for (SignTask task : pendingTasks) {
                myPendingTaskByContract.putIfAbsent(task.getContractId(), task);
            }
        }

        // Batch count amendments on caller's contracts and track latest activity timestamp
        Map<Long, Long> amendmentCountByContract = new HashMap<>();
        Map<Long, LocalDateTime> latestAmendmentAtByContract = new HashMap<>();
        List<ContractAmendment> amendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getOrgId, orgId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .in(ContractAmendment::getContractId, myContractIds)
        );
        if (amendments != null) {
            for (ContractAmendment amendment : amendments) {
                amendmentCountByContract.merge(amendment.getContractId(), 1L, Long::sum);
                LocalDateTime amendTime = amendment.getUpdatedAt() != null
                        ? amendment.getUpdatedAt()
                        : amendment.getCreatedAt();
                latestAmendmentAtByContract.merge(amendment.getContractId(), amendTime, this::maxTime);
            }
        }

        List<ContractOriginalSummaryDTO> summaries = new ArrayList<>();
        for (ContractTemplate template : templates) {
            LaborContract myContract = latestContractByTemplate.get(template.getId());
            if (myContract == null) {
                continue;
            }
            if (!matchesTemplateKeyword(template, trimmedKeyword)
                    && !matchesContractKeyword(myContract, trimmedKeyword)) {
                continue;
            }

            ContractTemplateVersion publishedVersion = latestPublishedMap.get(template.getId());
            SignTask myPendingTask = myPendingTaskByContract.get(myContract.getId());
            LocalDateTime latestActivityAt = maxTime(
                    myContract.getUpdatedAt() != null ? myContract.getUpdatedAt() : myContract.getCreatedAt(),
                    latestAmendmentAtByContract.get(myContract.getId())
            );
            if (myPendingTask != null) {
                latestActivityAt = maxTime(
                        latestActivityAt,
                        myPendingTask.getUpdatedAt() != null
                                ? myPendingTask.getUpdatedAt()
                                : myPendingTask.getCreatedAt()
                );
            }

            summaries.add(ContractOriginalSummaryDTO.builder()
                    .templateId(template.getId())
                    .templateCode(template.getTemplateCode())
                    .templateName(template.getTemplateName())
                    .category(template.getCategory())
                    .status(template.getStatus())
                    .sourceType(publishedVersion != null ? publishedVersion.getSourceType() : null)
                    .latestVersionNo(publishedVersion != null ? publishedVersion.getVersionNo() : null)
                    .latestPublishedVersionId(publishedVersion != null ? publishedVersion.getId() : null)
                    .latestPublishedVersionNo(publishedVersion != null ? publishedVersion.getVersionNo() : null)
                    .latestPublishedHash(publishedVersion != null ? publishedVersion.getTemplateFileHash() : null)
                    .signFieldCount(countSignFields(publishedVersion != null ? publishedVersion.getSignFieldsJson() : null))
                    .managerView(false)
                    .myContractId(myContract.getId())
                    .myContractNo(myContract.getContractNo())
                    .myContractStatus(myContract.getStatus())
                    .myCurrentVersionNo(myContract.getCurrentVersionNo())
                    .myPendingTaskId(myPendingTask != null ? myPendingTask.getId() : null)
                    .myPendingTaskType(myPendingTask != null ? myPendingTask.getTaskType() : null)
                    .myAmendmentCount(amendmentCountByContract.getOrDefault(myContract.getId(), 0L))
                    .latestActivityAt(latestActivityAt)
                    .build());
        }

        summaries.sort(Comparator
                .comparing(ContractOriginalSummaryDTO::getLatestActivityAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ContractOriginalSummaryDTO::getTemplateId, Comparator.nullsLast(Comparator.reverseOrder())));
        return summaries;
    }

    /**
     * Resolve organization display name for notification enrichment.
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
     * Resolve effective employee user ID from contract header or org_member fallback.
     */
    private Long resolveParticipantUserId(LaborContract contract, Map<Long, OrgMember> memberMap) {
        if (contract.getEmployeeUserId() != null) {
            return contract.getEmployeeUserId();
        }
        if (contract.getEmployeeMemberId() == null) {
            return null;
        }
        OrgMember member = memberMap.get(contract.getEmployeeMemberId());
        return member != null ? member.getUserId() : null;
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
     * Resolve employee display name preferring real name, signer fallback, then username.
     */
    private String resolveEmployeeDisplayName(SysUser user, String fallbackSignerName) {
        if (user != null && StringUtils.hasText(user.getRealName())) {
            return user.getRealName();
        }
        if (StringUtils.hasText(fallbackSignerName)) {
            return fallbackSignerName;
        }
        if (user != null) {
            return user.getUsername();
        }
        return null;
    }

    /**
     * Check whether a signer-template pair matches an optional case-insensitive exact status filter.
     */
    private boolean matchesSignerPairStatus(ContractSignerPairDTO dto, String normalizedStatus) {
        if (normalizedStatus == null) {
            return true;
        }
        if (!StringUtils.hasText(dto.getStatus())) {
            return false;
        }
        return dto.getStatus().equalsIgnoreCase(normalizedStatus);
    }

    /**
     * Check whether a signer-template pair matches an optional lowercase keyword substring filter.
     */
    private boolean matchesSignerPairKeyword(ContractSignerPairDTO dto, String lowercaseKeyword) {
        if (lowercaseKeyword == null) {
            return true;
        }
        return containsIgnoreCase(dto.getEmployeeName(), lowercaseKeyword)
                || containsIgnoreCase(dto.getEmployeeUsername(), lowercaseKeyword)
                || containsIgnoreCase(dto.getEmployeeNo(), lowercaseKeyword)
                || containsIgnoreCase(dto.getDeptName(), lowercaseKeyword)
                || containsIgnoreCase(dto.getTemplateName(), lowercaseKeyword)
                || containsIgnoreCase(dto.getTemplateCode(), lowercaseKeyword)
                || containsIgnoreCase(dto.getContractNo(), lowercaseKeyword)
                || containsIgnoreCase(dto.getTitle(), lowercaseKeyword);
    }

    /**
     * Mutable bucket aggregating contract counts, amendment counts, and preferred pending task per pair.
     */
    private static final class SignerPairAccumulator {

        private final LaborContract latestContract;
        private final ContractTemplate template;
        private final OrgMember member;
        private final Long employeeUserId;
        private final String employeeName;
        private final String employeeUsername;
        private final String employeeAvatarUrl;
        private final String deptName;
        private long contractCount;
        private long amendmentCount;
        private SignTask pendingTask;

        private SignerPairAccumulator(
                LaborContract latestContract,
                ContractTemplate template,
                OrgMember member,
                Long employeeUserId,
                String employeeName,
                String employeeUsername,
                String employeeAvatarUrl,
                String deptName
        ) {
            this.latestContract    = latestContract;
            this.template          = template;
            this.member            = member;
            this.employeeUserId    = employeeUserId;
            this.employeeName      = employeeName;
            this.employeeUsername  = employeeUsername;
            this.employeeAvatarUrl = employeeAvatarUrl;
            this.deptName          = deptName;
        }

        /**
         * Materialize the accumulated signer-template bucket into a response DTO.
         */
        private ContractSignerPairDTO toDTO() {
            return ContractSignerPairDTO.builder()
                    .contractId(latestContract.getId())
                    .contractNo(latestContract.getContractNo())
                    .title(latestContract.getTitle())
                    .contractType(latestContract.getContractType())
                    .templateId(latestContract.getTemplateId())
                    .templateName(template != null ? template.getTemplateName() : null)
                    .templateCode(template != null ? template.getTemplateCode() : null)
                    .category(template != null ? template.getCategory() : null)
                    .employeeMemberId(latestContract.getEmployeeMemberId())
                    .employeeUserId(employeeUserId)
                    .employeeName(employeeName)
                    .employeeUsername(employeeUsername)
                    .employeeAvatarUrl(employeeAvatarUrl)
                    .employeeNo(member != null ? member.getEmployeeNo() : null)
                    .deptName(deptName)
                    .status(latestContract.getStatus())
                    .chainStatus(latestContract.getChainStatus())
                    .currentVersionNo(latestContract.getCurrentVersionNo())
                    .finalFileHash(latestContract.getFinalFileHash())
                    .amendmentCount(amendmentCount)
                    .contractCount(contractCount)
                    .iterationCount(contractCount + amendmentCount)
                    .pendingTaskId(pendingTask != null ? pendingTask.getId() : null)
                    .pendingTaskType(pendingTask != null ? pendingTask.getTaskType() : null)
                    .updatedAt(latestContract.getUpdatedAt())
                    .createdAt(latestContract.getCreatedAt())
                    .build();
        }
    }

    /**
     * Check whether a template header matches an optional lowercase keyword.
     */
    private boolean matchesTemplateKeyword(ContractTemplate template, String trimmedKeyword) {
        if (trimmedKeyword == null) {
            return true;
        }
        return containsIgnoreCase(template.getTemplateCode(), trimmedKeyword)
                || containsIgnoreCase(template.getTemplateName(), trimmedKeyword)
                || containsIgnoreCase(template.getCategory(), trimmedKeyword);
    }

    /**
     * Check whether a contract matches an optional lowercase keyword.
     */
    private boolean matchesContractKeyword(LaborContract contract, String trimmedKeyword) {
        if (trimmedKeyword == null) {
            return true;
        }
        return containsIgnoreCase(contract.getContractNo(), trimmedKeyword)
                || containsIgnoreCase(contract.getTitle(), trimmedKeyword);
    }

    /**
     * Perform a null-safe case-insensitive substring check.
     */
    private boolean containsIgnoreCase(String value, String lowercaseTerm) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        return value.toLowerCase().contains(lowercaseTerm);
    }

    /**
     * Count sign field definitions stored inside signFieldsJson safely.
     */
    private int countSignFields(String signFieldsJson) {
        if (!StringUtils.hasText(signFieldsJson)) {
            return 0;
        }
        try {
            JsonNode node = objectMapper.readTree(signFieldsJson);
            if (node != null && node.isArray()) {
                return node.size();
            }
            return 0;
        } catch (Exception ex) {
            return 0;
        }
    }

    /**
     * Build a stable employee deduplication key for signed/on-chain member counts.
     */
    private String buildSignedMemberKey(LaborContract contract) {
        if (contract.getEmployeeMemberId() != null) {
            return "M:" + contract.getEmployeeMemberId();
        }
        if (contract.getEmployeeUserId() != null) {
            return "U:" + contract.getEmployeeUserId();
        }
        return "C:" + contract.getId();
    }

    /**
     * Return the later of two nullable LocalDateTime timestamps.
     */
    private LocalDateTime maxTime(LocalDateTime first, LocalDateTime second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        if (second.isAfter(first)) {
            return second;
        }
        return first;
    }

    /**
     * Persist ordered contract signers sorted ascending by signOrder.
     */
    private void persistOrderedSigners(Long contractId, List<ContractSignerItem> signers, LocalDateTime now) {
        for (ContractSignerItem item : signers) {
            ContractSigner signer = new ContractSigner();
            signer.setContractId(contractId);
            signer.setOrgMemberId(item.getOrgMemberId());
            signer.setUserId(item.getUserId());
            signer.setSealId(item.getSealId());
            signer.setSignerRole(item.getSignerRole().trim().toUpperCase());
            signer.setSignerName(item.getSignerName().trim());
            signer.setSignerPhone(item.getSignerPhone());
            signer.setSignOrder(item.getSignOrder());
            signer.setSignStatus(ContractWorkflowConstants.SIGNER_STATUS_PENDING);
            signer.setSignDeadline(item.getSignDeadline());
            signer.setCreatedAt(now);
            signer.setUpdatedAt(now);
            signerMapper.insert(signer);
        }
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
     * Load versions ordered ascending by versionNo.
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
     * Load amendments scoped to orgId ordered ascending by creation time.
     */
    private List<ContractAmendment> loadAmendments(Long contractId, Long orgId) {
        List<ContractAmendment> amendments = amendmentMapper.selectList(
                new LambdaQueryWrapper<ContractAmendment>()
                        .eq(ContractAmendment::getContractId, contractId)
                        .eq(ContractAmendment::getOrgId, orgId)
                        .eq(ContractAmendment::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .orderByAsc(ContractAmendment::getCreatedAt)
        );
        return amendments != null ? amendments : Collections.emptyList();
    }

    /**
     * Load signing tasks scoped to orgId ordered by signOrder and creation time.
     */
    private List<SignTask> loadTasks(Long contractId, Long orgId) {
        List<SignTask> tasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .eq(SignTask::getContractId, contractId)
                        .eq(SignTask::getOrgId, orgId)
                        .eq(SignTask::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .orderByAsc(SignTask::getCreatedAt)
                        .orderByAsc(SignTask::getSignOrder)
        );
        return tasks != null ? tasks : Collections.emptyList();
    }

    /**
     * Build immutable template snapshot DTO for a single templateVersionId.
     */
    private TemplateSnapshotInfo buildTemplateSnapshot(Long templateVersionId) {
        if (templateVersionId == null) {
            return null;
        }
        ContractTemplateVersion version = templateVersionMapper.selectById(templateVersionId);
        if (version == null) {
            return null;
        }
        ContractTemplate template = templateMapper.selectById(version.getTemplateId());
        return toSnapshot(template, version);
    }

    /**
     * Batch-load template snapshot DTOs for a page of contracts to prevent N+1 queries.
     */
    private Map<Long, TemplateSnapshotInfo> batchLoadTemplateSnapshots(List<LaborContract> contracts) {
        Set<Long> versionIds = new HashSet<>();
        Set<Long> templateIds = new HashSet<>();
        for (LaborContract contract : contracts) {
            if (contract.getTemplateVersionId() != null) {
                versionIds.add(contract.getTemplateVersionId());
            }
            if (contract.getTemplateId() != null) {
                templateIds.add(contract.getTemplateId());
            }
        }
        if (versionIds.isEmpty()) {
            return Collections.emptyMap();
        }

        List<ContractTemplateVersion> versions = templateVersionMapper.selectBatchIds(versionIds);
        Map<Long, ContractTemplate> templateMap = new HashMap<>();
        if (!templateIds.isEmpty()) {
            List<ContractTemplate> templates = templateMapper.selectBatchIds(templateIds);
            if (templates != null) {
                for (ContractTemplate tpl : templates) {
                    templateMap.put(tpl.getId(), tpl);
                }
            }
        }

        Map<Long, TemplateSnapshotInfo> result = new HashMap<>();
        if (versions != null) {
            for (ContractTemplateVersion version : versions) {
                result.put(version.getId(), toSnapshot(templateMap.get(version.getTemplateId()), version));
            }
        }
        return result;
    }

    /**
     * Convert template header and version entities into a snapshot summary DTO.
     */
    private TemplateSnapshotInfo toSnapshot(ContractTemplate template, ContractTemplateVersion version) {
        return TemplateSnapshotInfo.builder()
                .templateId(version.getTemplateId())
                .templateCode(template != null ? template.getTemplateCode() : null)
                .templateName(template != null ? template.getTemplateName() : null)
                .templateVersionId(version.getId())
                .versionNo(version.getVersionNo())
                .templateFileName(version.getTemplateFileName())
                .templateFileHash(version.getTemplateFileHash())
                .publishStatus(version.getPublishStatus())
                .chainStatus(version.getChainStatus())
                .chainEvidenceId(version.getChainEvidenceId())
                .publishedAt(version.getPublishedAt())
                .build();
    }

    /**
     * Find final version record (is_final=1) for a contract if one exists.
     */
    private ContractVersion findFinalVersion(Long contractId) {
        return versionMapper.selectOne(
                new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getContractId, contractId)
                        .eq(ContractVersion::getIsFinal, CommonConstants.FLAG_YES)
                        .orderByDesc(ContractVersion::getVersionNo)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Verify signer orders are strictly unique positive integers starting from 1 without gaps.
     */
    private void validateSignerOrders(List<ContractSignerItem> signers) {
        Set<Integer> seen = HashSet.newHashSet(signers.size());
        for (ContractSignerItem item : signers) {
            if (!seen.add(item.getSignOrder())) {
                throw new BusinessException(
                        ResultCode.SIGN_ORDER_VIOLATION,
                        "Duplicate signOrder detected: " + item.getSignOrder()
                );
            }
        }
        for (int expected = 1; expected <= signers.size(); expected++) {
            if (!seen.contains(expected)) {
                throw new BusinessException(
                        ResultCode.SIGN_ORDER_VIOLATION,
                        "signOrder sequence must be contiguous starting from 1; missing order: " + expected
                );
            }
        }
    }

    /**
     * Generate a unique prefixed business number.
     */
    private String generateNo(String prefix, LocalDateTime now) {
        return prefix
                + now.format(NO_TIME_FORMAT)
                + "-"
                + UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase();
    }

    /**
     * Generate a unique signing task number.
     */
    private String generateTaskNo(Long contractId, Integer signOrder) {
        return CommonConstants.TASK_NO_PREFIX
                + contractId
                + "-"
                + signOrder
                + "-"
                + UUID.randomUUID().toString().replace("-", "")
                .substring(0, CommonConstants.RANDOM_SUFFIX_LEN_SHORT)
                .toUpperCase();
    }
}
