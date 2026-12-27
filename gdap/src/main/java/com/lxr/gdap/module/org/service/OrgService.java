package com.lxr.gdap.module.org.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.common.constant.RoleConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.notify.service.NotificationService;
import com.lxr.gdap.module.org.dto.DepartmentCreateRequest;
import com.lxr.gdap.module.org.dto.DepartmentUpdateRequest;
import com.lxr.gdap.module.org.dto.MemberAddRequest;
import com.lxr.gdap.module.org.dto.MemberRolesUpdateRequest;
import com.lxr.gdap.module.org.dto.MemberStatusUpdateRequest;
import com.lxr.gdap.module.org.dto.OrgMemberDTO;
import com.lxr.gdap.module.org.dto.OrganizationCreateRequest;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.OrgMemberRole;
import com.lxr.gdap.module.org.entity.SysDepartment;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.entity.SysRole;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.OrgMemberRoleMapper;
import com.lxr.gdap.module.org.mapper.SysDepartmentMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.org.mapper.SysRoleMapper;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgAccessService;
import com.lxr.gdap.security.OrgContext;
import com.lxr.gdap.security.SecurityUtils;
import com.lxr.gdap.storage.ImageAssetValidator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Organization management service for tenant creation, departments, and member lifecycle.
 */
@Service
public class OrgService {

    private static final int MAX_LOGO_BYTES = 2 * 1024 * 1024;
    private static final String COLUMN_PASSWORD_HASH = "password_hash";
    private static final Set<String> VALID_MEMBER_STATUSES = Set.of(
            ContractWorkflowConstants.MEMBER_STATUS_ACTIVE,
            ContractWorkflowConstants.MEMBER_STATUS_LEFT,
            ContractWorkflowConstants.MEMBER_STATUS_SUSPENDED,
            ContractWorkflowConstants.MEMBER_STATUS_PENDING_APPROVAL
    );

    private final SysOrganizationMapper organizationMapper;
    private final SysDepartmentMapper departmentMapper;
    private final SysUserMapper userMapper;
    private final OrgMemberMapper memberMapper;
    private final OrgMemberRoleMapper memberRoleMapper;
    private final SysRoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;
    private final OrgAccessService orgAccessService;
    private final NotificationService notificationService;
    private final ContractStorageService storageService;

    /**
     * Construct organization service.
     */
    public OrgService(
            SysOrganizationMapper organizationMapper,
            SysDepartmentMapper departmentMapper,
            SysUserMapper userMapper,
            OrgMemberMapper memberMapper,
            OrgMemberRoleMapper memberRoleMapper,
            SysRoleMapper roleMapper,
            PasswordEncoder passwordEncoder,
            OrgAccessService orgAccessService,
            NotificationService notificationService,
            ContractStorageService storageService
    ) {
        this.organizationMapper  = organizationMapper;
        this.departmentMapper    = departmentMapper;
        this.userMapper          = userMapper;
        this.memberMapper        = memberMapper;
        this.memberRoleMapper    = memberRoleMapper;
        this.roleMapper          = roleMapper;
        this.passwordEncoder     = passwordEncoder;
        this.orgAccessService    = orgAccessService;
        this.notificationService = notificationService;
        this.storageService      = storageService;
    }

    /**
     * Upload and replace the active organization's public logo image.
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> updateOrgLogo(MultipartFile file) {
        Long orgId = OrgContext.requireOrgId();
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Logo image file is required");
        }
        byte[] imageBytes;
        try {
            imageBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Failed to read logo image file");
        }

        ImageAssetValidator.DetectedImage detected = ImageAssetValidator.validate(
                imageBytes,
                MAX_LOGO_BYTES,
                "organization logo"
        );
        SysOrganization org = organizationMapper.selectById(orgId);
        if (org == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Organization not found: " + orgId);
        }

        String oldKey = org.getLogoObjectKey();
        String fileName = UUID.randomUUID().toString().replace("-", "") + detected.extension();
        String newKey = storageService.writeOrgLogoKey(orgId, fileName, imageBytes, detected.contentType());

        // Persist new logo object key and remove previous asset quietly
        organizationMapper.update(
                null,
                new LambdaUpdateWrapper<SysOrganization>()
                        .eq(SysOrganization::getId, orgId)
                        .set(SysOrganization::getLogoObjectKey, newKey)
                        .set(SysOrganization::getUpdatedAt, LocalDateTime.now())
        );
        if (StringUtils.hasText(oldKey) && !oldKey.equals(newKey)) {
            storageService.deletePublicQuietly(oldKey);
        }

        String logoUrl = storageService.resolvePublicUrl(newKey);
        return Map.of(
                "logoObjectKey", newKey,
                "logoUrl", logoUrl != null ? logoUrl : ""
        );
    }

    /**
     * Create a new organization tenant and enroll the creator as ACTIVE ORG_OWNER.
     */
    @Transactional(rollbackFor = Exception.class)
    public SysOrganization createOrganization(OrganizationCreateRequest request) {
        LoginUser creator = SecurityUtils.requireCurrentUser();
        String uscc = request.getUnifiedSocialCreditCode().trim();

        // Enforce unique unified social credit code
        Long exists = organizationMapper.selectCount(
                new LambdaQueryWrapper<SysOrganization>()
                        .eq(SysOrganization::getUnifiedSocialCreditCode, uscc)
        );
        if (exists != null && exists > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Unified social credit code already exists");
        }

        // Persist organization entity
        LocalDateTime now = LocalDateTime.now();
        SysOrganization org = new SysOrganization();
        org.setOrgName(request.getOrgName().trim());
        org.setUnifiedSocialCreditCode(uscc);
        org.setLegalRepresentative(request.getLegalRepresentative().trim());
        org.setOwnerUserId(creator.getUserId());
        org.setContactPhone(normalizeOptional(request.getContactPhone()));
        org.setContactEmail(normalizeOptional(request.getContactEmail()));
        org.setAddress(normalizeOptional(request.getAddress()));
        org.setStatus(CommonConstants.STATUS_ENABLED);
        org.setCreatedAt(now);
        org.setUpdatedAt(now);
        org.setDeleted(CommonConstants.DELETED_NO);
        organizationMapper.insert(org);

        // Enroll creator as ACTIVE member of the new organization
        OrgMember member = new OrgMember();
        member.setOrgId(org.getId());
        member.setUserId(creator.getUserId());
        member.setMemberStatus(ContractWorkflowConstants.MEMBER_STATUS_ACTIVE);
        member.setJoinedAt(now);
        member.setCreatedAt(now);
        member.setUpdatedAt(now);
        memberMapper.insert(member);

        // Assign platform preset ORG_OWNER role
        SysRole ownerRole = requireSystemRole(RoleConstants.ORG_OWNER);
        OrgMemberRole memberRole = new OrgMemberRole();
        memberRole.setOrgId(org.getId());
        memberRole.setMemberId(member.getId());
        memberRole.setRoleId(ownerRole.getId());
        memberRole.setAssignedByMemberId(member.getId());
        memberRole.setCreatedAt(now);
        memberRoleMapper.insert(memberRole);

        // Clear any stale permission cache entry for the creator
        orgAccessService.evictOrgPermCache(org.getId(), creator.getUserId());
        return org;
    }

    /**
     * List departments belonging to the active organization.
     */
    public List<SysDepartment> listDepartments() {
        Long orgId = OrgContext.requireOrgId();
        List<SysDepartment> departments = departmentMapper.selectList(
                new LambdaQueryWrapper<SysDepartment>()
                        .eq(SysDepartment::getOrgId, orgId)
                        .orderByAsc(SysDepartment::getSortOrder)
                        .orderByAsc(SysDepartment::getId)
                        .last(CommonConstants.LIMIT_MAX_LIST_SQL)
        );
        return departments != null ? departments : Collections.emptyList();
    }

    /**
     * Create a department scoped to the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public SysDepartment createDepartment(DepartmentCreateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        String deptCode = request.getDeptCode().trim();

        // Validate optional parent department belongs to the same organization
        if (request.getParentId() != null) {
            requireDepartmentInOrg(orgId, request.getParentId());
        }

        // Enforce unique department code within organization
        Long duplicateCount = departmentMapper.selectCount(
                new LambdaQueryWrapper<SysDepartment>()
                        .eq(SysDepartment::getOrgId, orgId)
                        .eq(SysDepartment::getDeptCode, deptCode)
        );
        if (duplicateCount != null && duplicateCount > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Department code already exists in organization");
        }

        // Persist department record
        LocalDateTime now = LocalDateTime.now();
        SysDepartment dept = new SysDepartment();
        dept.setOrgId(orgId);
        dept.setParentId(request.getParentId());
        dept.setDeptName(request.getDeptName().trim());
        dept.setDeptCode(deptCode);
        dept.setLeaderName(normalizeOptional(request.getLeaderName()));
        dept.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        dept.setStatus(CommonConstants.STATUS_ENABLED);
        dept.setCreatedAt(now);
        dept.setUpdatedAt(now);
        dept.setDeleted(CommonConstants.DELETED_NO);
        departmentMapper.insert(dept);
        return dept;
    }

    /**
     * Update an existing department strictly scoped to the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public SysDepartment updateDepartment(Long deptId, DepartmentUpdateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        SysDepartment dept = requireDepartmentInOrg(orgId, deptId);

        // Validate parent update does not escape org or create a cycle
        if (request.getParentId() != null) {
            validateParentChange(orgId, deptId, request.getParentId());
            dept.setParentId(request.getParentId());
        }

        // Validate deptCode uniqueness if changed
        if (StringUtils.hasText(request.getDeptCode())) {
            String nextCode = request.getDeptCode().trim();
            if (!nextCode.equals(dept.getDeptCode())) {
                Long duplicateCount = departmentMapper.selectCount(
                        new LambdaQueryWrapper<SysDepartment>()
                                .eq(SysDepartment::getOrgId, orgId)
                                .eq(SysDepartment::getDeptCode, nextCode)
                                .ne(SysDepartment::getId, deptId)
                );
                if (duplicateCount != null && duplicateCount > 0L) {
                    throw new BusinessException(ResultCode.CONFLICT, "Department code already exists in organization");
                }
                dept.setDeptCode(nextCode);
            }
        }

        if (StringUtils.hasText(request.getDeptName())) {
            dept.setDeptName(request.getDeptName().trim());
        }
        if (request.getLeaderName() != null) {
            dept.setLeaderName(normalizeOptional(request.getLeaderName()));
        }
        if (request.getSortOrder() != null) {
            dept.setSortOrder(request.getSortOrder());
        }
        if (request.getStatus() != null) {
            if (!Objects.equals(request.getStatus(), 0) && !Objects.equals(request.getStatus(), 1)) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Department status must be 0 or 1");
            }
            dept.setStatus(request.getStatus());
        }

        dept.setUpdatedAt(LocalDateTime.now());
        departmentMapper.updateById(dept);
        return dept;
    }

    /**
     * List members of the active organization enriched with user profile, department, and roles.
     */
    public List<OrgMemberDTO> listMembers(String memberStatus, Long deptId, String keyword) {
        Long orgId = OrgContext.requireOrgId();
        LambdaQueryWrapper<OrgMember> wrapper = new LambdaQueryWrapper<OrgMember>()
                .eq(OrgMember::getOrgId, orgId)
                .orderByAsc(OrgMember::getId)
                .last(CommonConstants.LIMIT_MAX_LIST_SQL);
        if (StringUtils.hasText(memberStatus)) {
            wrapper.eq(OrgMember::getMemberStatus, memberStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (deptId != null) {
            wrapper.eq(OrgMember::getDeptId, deptId);
        }

        List<OrgMember> members = memberMapper.selectList(wrapper);
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }

        List<OrgMemberDTO> dtos = buildMemberDTOs(orgId, members);
        if (!StringUtils.hasText(keyword)) {
            return dtos;
        }

        String lowerKeyword = keyword.trim().toLowerCase(Locale.ROOT);
        return dtos.stream()
                .filter(dto -> matchesKeyword(dto, lowerKeyword))
                .toList();
    }

    /**
     * Link an existing global user or create a new user account and enroll them into the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgMemberDTO addMember(MemberAddRequest request) {
        Long orgId = OrgContext.requireOrgId();
        Long operatorMemberId = OrgContext.getMemberIdOrNull();

        // Validate optional department belongs to active organization
        if (request.getDeptId() != null) {
            requireDepartmentInOrg(orgId, request.getDeptId());
        }

        // Resolve target roles (defaults to system EMPLOYEE role)
        List<SysRole> targetRoles = resolveTargetRoles(orgId, request.getRoleIds());

        // Resolve existing global user or provision a new account
        SysUser user = resolveOrCreateGlobalUser(request);
        LocalDateTime now = LocalDateTime.now();

        OrgMember member = memberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, orgId)
                        .eq(OrgMember::getUserId, user.getId())
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (member != null) {
            if (ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(member.getMemberStatus())) {
                throw new BusinessException(ResultCode.CONFLICT, "User is already an active member of this organization");
            }
            if (ContractWorkflowConstants.MEMBER_STATUS_SUSPENDED.equals(member.getMemberStatus())) {
                throw new BusinessException(ResultCode.CONFLICT, "Suspended member must be re-enabled via status update");
            }

            // Reactivate LEFT or PENDING_APPROVAL membership
            memberMapper.update(
                    null,
                    new LambdaUpdateWrapper<OrgMember>()
                            .eq(OrgMember::getId, member.getId())
                            .eq(OrgMember::getOrgId, orgId)
                            .set(OrgMember::getDeptId, request.getDeptId())
                            .set(OrgMember::getEmployeeNo, normalizeOptional(request.getEmployeeNo()))
                            .set(OrgMember::getMemberStatus, ContractWorkflowConstants.MEMBER_STATUS_ACTIVE)
                            .set(OrgMember::getJoinedAt, now)
                            .set(OrgMember::getLeftAt, null)
                            .set(OrgMember::getUpdatedAt, now)
            );
            member = memberMapper.selectById(member.getId());
        } else {
            member = new OrgMember();
            member.setOrgId(orgId);
            member.setUserId(user.getId());
            member.setDeptId(request.getDeptId());
            member.setEmployeeNo(normalizeOptional(request.getEmployeeNo()));
            member.setMemberStatus(ContractWorkflowConstants.MEMBER_STATUS_ACTIVE);
            member.setJoinedAt(now);
            member.setCreatedAt(now);
            member.setUpdatedAt(now);
            memberMapper.insert(member);
        }

        // Replace member role assignments and evict cached permissions
        replaceMemberRoles(orgId, member.getId(), targetRoles, operatorMemberId, now);
        orgAccessService.evictOrgPermCache(orgId, user.getId());

        // Notify other active org managers about the new/reactivated member
        notifyManagersMemberChange(
                orgId,
                member.getId(),
                user,
                "成员新增通知",
                "已加入组织"
        );
        return buildMemberDTOs(orgId, List.of(member)).get(0);
    }

    /**
     * Update a member's lifecycle status while preventing removal of the last active ORG_OWNER.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgMemberDTO updateMemberStatus(Long memberId, MemberStatusUpdateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        String targetStatus = request.getMemberStatus().trim().toUpperCase(Locale.ROOT);
        if (!VALID_MEMBER_STATUSES.contains(targetStatus)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported memberStatus: " + targetStatus);
        }

        OrgMember member = requireMemberInOrg(orgId, memberId);
        String previousStatus = member.getMemberStatus();
        boolean leavingActive = ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(previousStatus)
                && !ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(targetStatus);
        if (leavingActive && isMemberOwner(orgId, memberId)) {
            long otherOwners = countOtherActiveOwners(orgId, memberId);
            if (otherOwners == 0L) {
                throw new BusinessException(
                        ResultCode.CONFLICT,
                        "Cannot disable or remove the last active ORG_OWNER"
                );
            }
        }

        // Apply status transition and maintain leftAt explicitly for NULL updates
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<OrgMember> updateWrapper = new LambdaUpdateWrapper<OrgMember>()
                .eq(OrgMember::getId, memberId)
                .eq(OrgMember::getOrgId, orgId)
                .set(OrgMember::getMemberStatus, targetStatus)
                .set(OrgMember::getUpdatedAt, now);
        if (ContractWorkflowConstants.MEMBER_STATUS_LEFT.equals(targetStatus)) {
            updateWrapper.set(OrgMember::getLeftAt, now);
        }
        if (ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(targetStatus)) {
            updateWrapper.set(OrgMember::getLeftAt, null);
        }
        memberMapper.update(null, updateWrapper);

        // Immediately invalidate member permission cache
        orgAccessService.evictOrgPermCache(orgId, member.getUserId());
        OrgMember updated = requireMemberInOrg(orgId, memberId);

        // Notify other active org managers when membership status actually transitions
        if (!Objects.equals(previousStatus, targetStatus)) {
            SysUser targetUser = userMapper.selectById(member.getUserId());
            if (targetUser != null) {
                notifyManagersMemberChange(
                        orgId,
                        updated.getId(),
                        targetUser,
                        "人员状态变动通知",
                        "状态已由「" + formatMemberStatusLabel(previousStatus) + "」变更为「"
                                + formatMemberStatusLabel(targetStatus) + "」"
                );
            }
        }
        return buildMemberDTOs(orgId, List.of(updated)).get(0);
    }

    /**
     * Replace role assignments for a member while protecting the last active ORG_OWNER.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgMemberDTO updateMemberRoles(Long memberId, MemberRolesUpdateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        Long operatorMemberId = OrgContext.getMemberIdOrNull();
        OrgMember member = requireMemberInOrg(orgId, memberId);

        // Validate deduplicated target roles belong to system or active organization
        List<SysRole> targetRoles = resolveTargetRoles(orgId, request.getRoleIds());
        boolean keepsOwner = targetRoles.stream()
                .anyMatch(role -> RoleConstants.ORG_OWNER.equals(role.getRoleCode()));
        boolean isActive = ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(member.getMemberStatus());
        if (isActive && isMemberOwner(orgId, memberId) && !keepsOwner) {
            long otherOwners = countOtherActiveOwners(orgId, memberId);
            if (otherOwners == 0L) {
                throw new BusinessException(
                        ResultCode.CONFLICT,
                        "Cannot remove ORG_OWNER role from the last active owner"
                );
            }
        }

        replaceMemberRoles(orgId, memberId, targetRoles, operatorMemberId, LocalDateTime.now());
        orgAccessService.evictOrgPermCache(orgId, member.getUserId());
        return buildMemberDTOs(orgId, List.of(member)).get(0);
    }

    /**
     * Format membership status code into concise Chinese text for notifications.
     */
    private String formatMemberStatusLabel(String status) {
        if (ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(status)) {
            return "在职";
        }
        if (ContractWorkflowConstants.MEMBER_STATUS_LEFT.equals(status)) {
            return "已离职";
        }
        if (ContractWorkflowConstants.MEMBER_STATUS_SUSPENDED.equals(status)) {
            return "已暂停";
        }
        if (ContractWorkflowConstants.MEMBER_STATUS_PENDING_APPROVAL.equals(status)) {
            return "待审批";
        }
        return status != null ? status : "未知";
    }

    /**
     * Notify other active organization managers about personnel changes (never sent to regular employees).
     */
    private void notifyManagersMemberChange(
            Long orgId,
            Long memberId,
            SysUser targetUser,
            String title,
            String changeDesc
    ) {
        SysOrganization org = organizationMapper.selectById(orgId);
        String orgName = org != null ? org.getOrgName() : ("组织 #" + orgId);
        Set<Long> managerUserIds = orgAccessService.findActiveUserIdsWithAnyPermission(
                orgId,
                Set.of(PermissionConstants.ORG_MEMBER_MANAGE, PermissionConstants.ORG_MANAGE)
        );
        if (managerUserIds.isEmpty()) {
            return;
        }

        LoginUser operator = SecurityUtils.getCurrentUserOrNull();
        Long operatorUserId = operator != null ? operator.getUserId() : null;
        String displayName = StringUtils.hasText(targetUser.getRealName())
                ? targetUser.getRealName()
                : targetUser.getUsername();
        String content = "成员 " + displayName + "（" + targetUser.getUsername() + "）在「" + orgName + "」" + changeDesc + "。";

        for (Long managerUserId : managerUserIds) {
            if (operatorUserId != null && Objects.equals(managerUserId, operatorUserId)) {
                continue;
            }
            notificationService.sendAsync(
                    managerUserId,
                    orgId,
                    orgName,
                    ContractWorkflowConstants.NOTIFY_BIZ_MEMBER_CHANGE,
                    memberId,
                    "/org/users",
                    title,
                    content
            );
        }
    }

    /**
     * Load an existing global user by userId/username or create a new user account.
     */
    private SysUser resolveOrCreateGlobalUser(MemberAddRequest request) {
        if (request.getUserId() != null) {
            SysUser user = userMapper.selectById(request.getUserId());
            if (user == null) {
                throw new BusinessException(ResultCode.NOT_FOUND, "User not found: " + request.getUserId());
            }
            return user;
        }
        if (!StringUtils.hasText(request.getUsername())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Either userId or username is required");
        }

        String username = request.getUsername().trim();
        SysUser existing = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, username)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (existing != null) {
            return existing;
        }

        // Create new global user account when username does not yet exist
        if (!StringUtils.hasText(request.getPassword()) || !StringUtils.hasText(request.getRealName())) {
            throw new BusinessException(
                    ResultCode.BAD_REQUEST,
                    "password and realName are required when creating a new user"
            );
        }
        LocalDateTime now = LocalDateTime.now();
        SysUser created = new SysUser();
        created.setUsername(username);
        created.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        created.setRealName(request.getRealName().trim());
        created.setPhone(normalizeOptional(request.getPhone()));
        created.setEmail(normalizeOptional(request.getEmail()));
        created.setIsVerifierEnabled(CommonConstants.FLAG_YES);
        created.setStatus(CommonConstants.STATUS_ENABLED);
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        created.setDeleted(CommonConstants.DELETED_NO);
        userMapper.insert(created);
        return created;
    }

    /**
     * Validate and resolve target roles for an organization (defaulting to system EMPLOYEE).
     */
    private List<SysRole> resolveTargetRoles(Long orgId, List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return List.of(requireSystemRole(RoleConstants.EMPLOYEE));
        }
        List<Long> uniqueIds = roleIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (uniqueIds.isEmpty()) {
            return List.of(requireSystemRole(RoleConstants.EMPLOYEE));
        }

        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .in(SysRole::getId, uniqueIds)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
        );
        if (roles == null || roles.size() != uniqueIds.size()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "One or more roleIds are invalid for this organization");
        }
        return roles;
    }

    /**
     * Replace all role bindings for a member inside an organization.
     */
    private void replaceMemberRoles(
            Long orgId,
            Long memberId,
            List<SysRole> roles,
            Long assignedByMemberId,
            LocalDateTime now
    ) {
        memberRoleMapper.delete(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .eq(OrgMemberRole::getMemberId, memberId)
        );
        for (SysRole role : roles) {
            OrgMemberRole binding = new OrgMemberRole();
            binding.setOrgId(orgId);
            binding.setMemberId(memberId);
            binding.setRoleId(role.getId());
            binding.setAssignedByMemberId(assignedByMemberId);
            binding.setCreatedAt(now);
            memberRoleMapper.insert(binding);
        }
    }

    /**
     * Check whether a member currently holds the system ORG_OWNER role.
     */
    private boolean isMemberOwner(Long orgId, Long memberId) {
        SysRole ownerRole = findSystemRole(RoleConstants.ORG_OWNER);
        if (ownerRole == null) {
            return false;
        }
        Long count = memberRoleMapper.selectCount(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .eq(OrgMemberRole::getMemberId, memberId)
                        .eq(OrgMemberRole::getRoleId, ownerRole.getId())
        );
        return count != null && count > 0L;
    }

    /**
     * Count other ACTIVE members in the organization holding the ORG_OWNER role.
     */
    private long countOtherActiveOwners(Long orgId, Long excludeMemberId) {
        SysRole ownerRole = findSystemRole(RoleConstants.ORG_OWNER);
        if (ownerRole == null) {
            return 0L;
        }
        List<OrgMemberRole> ownerBindings = memberRoleMapper.selectList(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .select(OrgMemberRole::getMemberId)
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .eq(OrgMemberRole::getRoleId, ownerRole.getId())
                        .ne(OrgMemberRole::getMemberId, excludeMemberId)
        );
        if (ownerBindings == null || ownerBindings.isEmpty()) {
            return 0L;
        }
        List<Long> candidateIds = ownerBindings.stream()
                .map(OrgMemberRole::getMemberId)
                .distinct()
                .toList();
        Long count = memberMapper.selectCount(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, orgId)
                        .eq(OrgMember::getMemberStatus, ContractWorkflowConstants.MEMBER_STATUS_ACTIVE)
                        .in(OrgMember::getId, candidateIds)
        );
        return count != null ? count : 0L;
    }

    /**
     * Verify a parent department update belongs to the same organization and introduces no cycle.
     */
    private void validateParentChange(Long orgId, Long deptId, Long targetParentId) {
        if (deptId.equals(targetParentId)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Department cannot be its own parent");
        }
        SysDepartment parent = requireDepartmentInOrg(orgId, targetParentId);
        Set<Long> visited = new HashSet<>();
        Long cursor = parent.getParentId();
        while (cursor != null) {
            if (deptId.equals(cursor) || !visited.add(cursor)) {
                throw new BusinessException(ResultCode.BAD_REQUEST, "Department parent change would create a cycle");
            }
            SysDepartment ancestor = departmentMapper.selectById(cursor);
            if (ancestor == null || !orgId.equals(ancestor.getOrgId())) {
                break;
            }
            cursor = ancestor.getParentId();
        }
    }

    /**
     * Batch-enrich OrgMember rows with user profile, department name, and assigned roles.
     */
    private List<OrgMemberDTO> buildMemberDTOs(Long orgId, List<OrgMember> members) {
        Set<Long> userIds = members.stream()
                .map(OrgMember::getUserId)
                .collect(Collectors.toSet());
        List<SysUser> users = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>()
                        .select(SysUser.class, info -> !COLUMN_PASSWORD_HASH.equals(info.getColumn()))
                        .in(SysUser::getId, userIds)
        );
        Map<Long, SysUser> userMap = new HashMap<>();
        if (users != null) {
            for (SysUser user : users) {
                userMap.put(user.getId(), user);
            }
        }

        // Batch-load departments referenced by members
        Set<Long> deptIds = members.stream()
                .map(OrgMember::getDeptId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNameMap = new HashMap<>();
        if (!deptIds.isEmpty()) {
            List<SysDepartment> depts = departmentMapper.selectList(
                    new LambdaQueryWrapper<SysDepartment>()
                            .eq(SysDepartment::getOrgId, orgId)
                            .in(SysDepartment::getId, deptIds)
            );
            if (depts != null) {
                for (SysDepartment dept : depts) {
                    deptNameMap.put(dept.getId(), dept.getDeptName());
                }
            }
        }

        // Batch-load member role assignments and definitions
        List<Long> memberIds = members.stream()
                .map(OrgMember::getId)
                .toList();
        List<OrgMemberRole> bindings = memberRoleMapper.selectList(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .in(OrgMemberRole::getMemberId, memberIds)
        );
        Map<Long, List<SysRole>> roleListByMember = loadRolesByMember(bindings);

        List<OrgMemberDTO> dtos = new ArrayList<>();
        for (OrgMember member : members) {
            SysUser user = userMap.get(member.getUserId());
            List<SysRole> roles = roleListByMember.getOrDefault(member.getId(), Collections.emptyList());
            dtos.add(OrgMemberDTO.builder()
                    .id(member.getId())
                    .orgId(member.getOrgId())
                    .userId(member.getUserId())
                    .username(user != null ? user.getUsername() : null)
                    .realName(user != null ? user.getRealName() : null)
                    .phone(user != null ? user.getPhone() : null)
                    .email(user != null ? user.getEmail() : null)
                    .deptId(member.getDeptId())
                    .deptName(member.getDeptId() != null ? deptNameMap.get(member.getDeptId()) : null)
                    .employeeNo(member.getEmployeeNo())
                    .memberStatus(member.getMemberStatus())
                    .roleIds(roles.stream().map(SysRole::getId).toList())
                    .roleCodes(roles.stream().map(SysRole::getRoleCode).collect(Collectors.toCollection(LinkedHashSet::new)).stream().toList())
                    .roleNames(roles.stream().map(SysRole::getRoleName).toList())
                    .joinedAt(member.getJoinedAt())
                    .leftAt(member.getLeftAt())
                    .build());
        }
        return dtos;
    }

    /**
     * Load roles indexed by member ID from raw member-role binding records.
     */
    private Map<Long, List<SysRole>> loadRolesByMember(List<OrgMemberRole> bindings) {
        if (bindings == null || bindings.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> roleIds = bindings.stream()
                .map(OrgMemberRole::getRoleId)
                .collect(Collectors.toSet());
        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .in(SysRole::getId, roleIds)
                        .orderByAsc(SysRole::getId)
        );
        Map<Long, SysRole> roleMap = new HashMap<>();
        if (roles != null) {
            for (SysRole role : roles) {
                roleMap.put(role.getId(), role);
            }
        }
        Map<Long, List<SysRole>> result = new HashMap<>();
        for (OrgMemberRole binding : bindings) {
            SysRole role = roleMap.get(binding.getRoleId());
            if (role != null) {
                result.computeIfAbsent(binding.getMemberId(), k -> new ArrayList<>()).add(role);
            }
        }
        return result;
    }

    /**
     * Match optional keyword against member username, real name, phone, or employee number.
     */
    private boolean matchesKeyword(OrgMemberDTO dto, String lowerKeyword) {
        return containsIgnoreCase(dto.getUsername(), lowerKeyword)
                || containsIgnoreCase(dto.getRealName(), lowerKeyword)
                || containsIgnoreCase(dto.getPhone(), lowerKeyword)
                || containsIgnoreCase(dto.getEmployeeNo(), lowerKeyword);
    }

    /**
     * Check whether a nullable string contains a lowercased substring.
     */
    private boolean containsIgnoreCase(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    /**
     * Load a department strictly scoped to the specified organization.
     */
    private SysDepartment requireDepartmentInOrg(Long orgId, Long deptId) {
        SysDepartment dept = departmentMapper.selectOne(
                new LambdaQueryWrapper<SysDepartment>()
                        .eq(SysDepartment::getId, deptId)
                        .eq(SysDepartment::getOrgId, orgId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (dept == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Department not found in organization: " + deptId);
        }
        return dept;
    }

    /**
     * Load a member strictly scoped to the specified organization.
     */
    private OrgMember requireMemberInOrg(Long orgId, Long memberId) {
        OrgMember member = memberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getId, memberId)
                        .eq(OrgMember::getOrgId, orgId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (member == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Member not found in organization: " + memberId);
        }
        return member;
    }

    /**
     * Find a platform preset role by code.
     */
    private SysRole findSystemRole(String roleCode) {
        return roleMapper.selectOne(
                new LambdaQueryWrapper<SysRole>()
                        .isNull(SysRole::getOrgId)
                        .eq(SysRole::getRoleCode, roleCode)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
    }

    /**
     * Load a required platform preset role or throw INTERNAL_ERROR.
     */
    private SysRole requireSystemRole(String roleCode) {
        SysRole role = findSystemRole(roleCode);
        if (role == null) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "System preset role is missing: " + roleCode);
        }
        return role;
    }

    /**
     * Trim optional text inputs and collapse blanks to null.
     */
    private String normalizeOptional(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }
}
