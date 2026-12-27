package com.lxr.gdap.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.module.org.dto.OrgSummaryDTO;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.OrgMemberRole;
import com.lxr.gdap.module.org.entity.SysDepartment;
import com.lxr.gdap.module.org.entity.SysOrganization;
import com.lxr.gdap.module.org.entity.SysPermission;
import com.lxr.gdap.module.org.entity.SysRole;
import com.lxr.gdap.module.org.entity.SysRolePermission;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.OrgMemberRoleMapper;
import com.lxr.gdap.module.org.mapper.SysDepartmentMapper;
import com.lxr.gdap.module.org.mapper.SysOrganizationMapper;
import com.lxr.gdap.module.org.mapper.SysPermissionMapper;
import com.lxr.gdap.module.org.mapper.SysRoleMapper;
import com.lxr.gdap.module.org.mapper.SysRolePermissionMapper;
import com.lxr.gdap.module.sign.entity.SignTask;
import com.lxr.gdap.module.sign.mapper.SignTaskMapper;
import com.lxr.gdap.storage.FileStorageGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolves organization memberships, merged RBAC permissions, cache lifecycle, and workspace fallback selection.
 */
@Slf4j
@Service
public class OrgAccessService {

    private static final long ORG_PERM_CACHE_TTL_SECONDS = 60L;

    private final SysOrganizationMapper organizationMapper;
    private final OrgMemberMapper memberMapper;
    private final SysDepartmentMapper departmentMapper;
    private final OrgMemberRoleMapper memberRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysPermissionMapper permissionMapper;
    private final SignTaskMapper signTaskMapper;
    private final CacheSupportService cacheSupportService;
    private final ObjectMapper objectMapper;
    private FileStorageGateway storageGateway;

    /**
     * Inject optional FileStorageGateway without breaking legacy unit test constructor.
     */
    @Autowired(required = false)
    public void setStorageGateway(FileStorageGateway storageGateway) {
        this.storageGateway = storageGateway;
    }

    /**
     * Construct organization access resolution service.
     */
    public OrgAccessService(
            SysOrganizationMapper organizationMapper,
            OrgMemberMapper memberMapper,
            SysDepartmentMapper departmentMapper,
            OrgMemberRoleMapper memberRoleMapper,
            SysRoleMapper roleMapper,
            SysRolePermissionMapper rolePermissionMapper,
            SysPermissionMapper permissionMapper,
            SignTaskMapper signTaskMapper,
            CacheSupportService cacheSupportService,
            ObjectMapper objectMapper
    ) {
        this.organizationMapper   = organizationMapper;
        this.memberMapper         = memberMapper;
        this.departmentMapper     = departmentMapper;
        this.memberRoleMapper     = memberRoleMapper;
        this.roleMapper           = roleMapper;
        this.rolePermissionMapper = rolePermissionMapper;
        this.permissionMapper     = permissionMapper;
        this.signTaskMapper       = signTaskMapper;
        this.cacheSupportService  = cacheSupportService;
        this.objectMapper         = objectMapper;
    }

    /**
     * Resolve organization member context and merged permissions with a 60-second cache.
     */
    public OrgContext.ContextData resolveMemberContext(Long userId, Long orgId) {
        if (userId == null || orgId == null) {
            return null;
        }

        // Check short-lived permission cache first
        String cacheKey = CacheKeyConstants.orgPermKey(orgId, userId);
        OrgContext.ContextData cached = readCachedContext(cacheKey);
        if (cached != null) {
            return cached;
        }

        // Load target organization and verify membership existence
        SysOrganization org = organizationMapper.selectById(orgId);
        if (org == null) {
            return null;
        }
        OrgMember member = memberMapper.selectOne(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getOrgId, orgId)
                        .eq(OrgMember::getUserId, userId)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (member == null) {
            return null;
        }

        // Resolve assigned active roles and merge effective permission codes
        boolean orgEnabled = Objects.equals(CommonConstants.STATUS_ENABLED, org.getStatus());
        boolean activeMember = ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(member.getMemberStatus());
        List<SysRole> roles = loadMemberRoles(orgId, member.getId());
        Set<String> roleCodes = roles.stream()
                .map(SysRole::getRoleCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> permissions = Collections.emptySet();
        if (orgEnabled && activeMember && !roles.isEmpty()) {
            permissions = loadRolePermissions(roles);
        }

        OrgContext.ContextData contextData = OrgContext.ContextData.builder()
                .orgId(org.getId())
                .orgName(org.getOrgName())
                .orgEnabled(orgEnabled)
                .memberId(member.getId())
                .deptId(member.getDeptId())
                .memberStatus(member.getMemberStatus())
                .roleCodes(Collections.unmodifiableSet(roleCodes))
                .permissions(Collections.unmodifiableSet(permissions))
                .build();

        // Cache resolved context snapshot for 60 seconds
        writeCachedContext(cacheKey, contextData);
        return contextData;
    }

    /**
     * Resolve display names of enabled roles assigned to a member in an organization.
     */
    public List<String> resolveMemberRoleNames(Long orgId, Long memberId) {
        if (orgId == null || memberId == null) {
            return Collections.emptyList();
        }
        List<SysRole> roles = loadMemberRoles(orgId, memberId);
        return roles.stream()
                .map(SysRole::getRoleName)
                .collect(Collectors.toList());
    }

    /**
     * Evict cached permission context for a single member inside an organization.
     */
    public void evictOrgPermCache(Long orgId, Long userId) {
        if (orgId == null || userId == null) {
            return;
        }
        cacheSupportService.delete(CacheKeyConstants.orgPermKey(orgId, userId));
    }

    /**
     * Evict cached permission contexts for all members belonging to an organization.
     */
    public void evictOrgAllMemberCaches(Long orgId) {
        if (orgId == null) {
            return;
        }
        List<OrgMember> members = memberMapper.selectList(
                new LambdaQueryWrapper<OrgMember>()
                        .select(OrgMember::getUserId)
                        .eq(OrgMember::getOrgId, orgId)
        );
        if (members == null || members.isEmpty()) {
            return;
        }
        for (OrgMember member : members) {
            evictOrgPermCache(orgId, member.getUserId());
        }
    }

    /**
     * List active memberships in enabled organizations with pending sign counts and default flag.
     */
    public List<OrgSummaryDTO> listActiveOrgs(Long userId, Long defaultOrgId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<OrgMember> members = memberMapper.selectList(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getUserId, userId)
                        .eq(OrgMember::getMemberStatus, ContractWorkflowConstants.MEMBER_STATUS_ACTIVE)
                        .orderByAsc(OrgMember::getOrgId)
        );
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }

        // Batch-load active organizations only
        List<Long> orgIds = members.stream()
                .map(OrgMember::getOrgId)
                .distinct()
                .toList();
        Map<Long, SysOrganization> orgMap = loadOrganizationMap(orgIds, true);
        if (orgMap.isEmpty()) {
            return Collections.emptyList();
        }

        List<OrgMember> visibleMembers = members.stream()
                .filter(member -> orgMap.containsKey(member.getOrgId()))
                .toList();
        Map<Long, Long> pendingSignMap = loadPendingSignCountMap(userId, new ArrayList<>(orgMap.keySet()));
        return buildOrgSummaries(visibleMembers, orgMap, defaultOrgId, pendingSignMap, true);
    }

    /**
     * List historical organizations where the user's membership status is LEFT.
     */
    public List<OrgSummaryDTO> listHistoricalOrgs(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<OrgMember> members = memberMapper.selectList(
                new LambdaQueryWrapper<OrgMember>()
                        .eq(OrgMember::getUserId, userId)
                        .eq(OrgMember::getMemberStatus, ContractWorkflowConstants.MEMBER_STATUS_LEFT)
                        .orderByDesc(OrgMember::getLeftAt)
                        .orderByAsc(OrgMember::getOrgId)
        );
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> orgIds = members.stream()
                .map(OrgMember::getOrgId)
                .distinct()
                .toList();
        Map<Long, SysOrganization> orgMap = loadOrganizationMap(orgIds, false);
        return buildOrgSummaries(members, orgMap, null, Collections.emptyMap(), false);
    }

    /**
     * Find user IDs of all ACTIVE members in an organization who hold any of the specified permissions.
     */
    public Set<Long> findActiveUserIdsWithAnyPermission(Long orgId, Set<String> permCodes) {
        if (orgId == null || permCodes == null || permCodes.isEmpty()) {
            return Collections.emptySet();
        }

        List<SysPermission> matchedPerms = permissionMapper.selectList(
                new LambdaQueryWrapper<SysPermission>()
                        .in(SysPermission::getPermCode, permCodes)
        );
        if (matchedPerms == null || matchedPerms.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> permIds = matchedPerms.stream()
                .map(SysPermission::getId)
                .collect(Collectors.toSet());

        List<SysRolePermission> rolePerms = rolePermissionMapper.selectList(
                new LambdaQueryWrapper<SysRolePermission>()
                        .in(SysRolePermission::getPermissionId, permIds)
        );
        if (rolePerms == null || rolePerms.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> roleIds = rolePerms.stream()
                .map(SysRolePermission::getRoleId)
                .collect(Collectors.toSet());

        List<SysRole> enabledRoles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .in(SysRole::getId, roleIds)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
        );
        if (enabledRoles == null || enabledRoles.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> validRoleIds = enabledRoles.stream()
                .map(SysRole::getId)
                .collect(Collectors.toSet());

        List<OrgMemberRole> assignments = memberRoleMapper.selectList(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .in(OrgMemberRole::getRoleId, validRoleIds)
        );
        if (assignments == null || assignments.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> memberIds = assignments.stream()
                .map(OrgMemberRole::getMemberId)
                .collect(Collectors.toSet());

        // Restrict strictly to ACTIVE memberships
        List<OrgMember> activeMembers = memberMapper.selectList(
                new LambdaQueryWrapper<OrgMember>()
                        .select(OrgMember::getUserId)
                        .eq(OrgMember::getOrgId, orgId)
                        .eq(OrgMember::getMemberStatus, ContractWorkflowConstants.MEMBER_STATUS_ACTIVE)
                        .in(OrgMember::getId, memberIds)
        );
        if (activeMembers == null || activeMembers.isEmpty()) {
            return Collections.emptySet();
        }
        return activeMembers.stream()
                .map(OrgMember::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Resolve effective default organization using the active-default, single-org, or picker fallback rule.
     */
    public Long resolveDefaultOrgId(Long requestedDefaultOrgId, List<OrgSummaryDTO> activeOrgs) {
        if (activeOrgs == null || activeOrgs.isEmpty()) {
            return null;
        }

        // Keep requested default when it remains an active membership
        if (requestedDefaultOrgId != null) {
            boolean stillActive = activeOrgs.stream()
                    .anyMatch(org -> requestedDefaultOrgId.equals(org.getOrgId()));
            if (stillActive) {
                return requestedDefaultOrgId;
            }
        }

        // Auto-select the sole active organization when the user belongs to exactly one
        if (activeOrgs.size() == 1) {
            return activeOrgs.get(0).getOrgId();
        }

        return null;
    }

    /**
     * Load enabled roles assigned to a specific member inside an organization.
     */
    private List<SysRole> loadMemberRoles(Long orgId, Long memberId) {
        List<OrgMemberRole> assignments = memberRoleMapper.selectList(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .eq(OrgMemberRole::getOrgId, orgId)
                        .eq(OrgMemberRole::getMemberId, memberId)
        );
        if (assignments == null || assignments.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> roleIds = assignments.stream()
                .map(OrgMemberRole::getRoleId)
                .distinct()
                .toList();
        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .in(SysRole::getId, roleIds)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
                        .orderByAsc(SysRole::getId)
        );
        return roles != null ? roles : Collections.emptyList();
    }

    /**
     * Merge permission codes granted by the provided roles.
     */
    private Set<String> loadRolePermissions(List<SysRole> roles) {
        List<Long> roleIds = roles.stream()
                .map(SysRole::getId)
                .distinct()
                .toList();
        List<SysRolePermission> rolePerms = rolePermissionMapper.selectList(
                new LambdaQueryWrapper<SysRolePermission>()
                        .in(SysRolePermission::getRoleId, roleIds)
        );
        if (rolePerms == null || rolePerms.isEmpty()) {
            return Collections.emptySet();
        }

        List<Long> permIds = rolePerms.stream()
                .map(SysRolePermission::getPermissionId)
                .distinct()
                .toList();
        List<SysPermission> permissions = permissionMapper.selectList(
                new LambdaQueryWrapper<SysPermission>()
                        .in(SysPermission::getId, permIds)
        );
        if (permissions == null || permissions.isEmpty()) {
            return Collections.emptySet();
        }
        return permissions.stream()
                .map(SysPermission::getPermCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Batch-load organizations keyed by organization ID.
     */
    private Map<Long, SysOrganization> loadOrganizationMap(List<Long> orgIds, boolean enabledOnly) {
        if (orgIds.isEmpty()) {
            return Collections.emptyMap();
        }
        LambdaQueryWrapper<SysOrganization> wrapper = new LambdaQueryWrapper<SysOrganization>()
                .in(SysOrganization::getId, orgIds);
        if (enabledOnly) {
            wrapper.eq(SysOrganization::getStatus, CommonConstants.STATUS_ENABLED);
        }
        List<SysOrganization> orgs = organizationMapper.selectList(wrapper);
        if (orgs == null || orgs.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, SysOrganization> map = new HashMap<>();
        for (SysOrganization org : orgs) {
            map.put(org.getId(), org);
        }
        return map;
    }

    /**
     * Count pending signing tasks per organization for the given user.
     */
    private Map<Long, Long> loadPendingSignCountMap(Long userId, List<Long> orgIds) {
        if (orgIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SignTask> pendingTasks = signTaskMapper.selectList(
                new LambdaQueryWrapper<SignTask>()
                        .select(SignTask::getOrgId)
                        .eq(SignTask::getAssigneeUserId, userId)
                        .eq(SignTask::getTaskStatus, ContractWorkflowConstants.TASK_STATUS_PENDING)
                        .in(SignTask::getOrgId, orgIds)
        );
        if (pendingTasks == null || pendingTasks.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (SignTask task : pendingTasks) {
            counts.merge(task.getOrgId(), 1L, Long::sum);
        }
        return counts;
    }

    /**
     * Assemble enriched OrgSummaryDTO items using batch-loaded departments and role assignments.
     */
    private List<OrgSummaryDTO> buildOrgSummaries(
            List<OrgMember> members,
            Map<Long, SysOrganization> orgMap,
            Long defaultOrgId,
            Map<Long, Long> pendingSignMap,
            boolean sortDefaultFirst
    ) {
        if (members.isEmpty()) {
            return Collections.emptyList();
        }

        // Batch-load departments referenced by memberships
        Set<Long> deptIds = members.stream()
                .map(OrgMember::getDeptId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNameMap = loadDepartmentNames(deptIds);

        // Batch-load member role assignments and role definitions
        List<Long> memberIds = members.stream()
                .map(OrgMember::getId)
                .toList();
        List<OrgMemberRole> assignments = memberRoleMapper.selectList(
                new LambdaQueryWrapper<OrgMemberRole>()
                        .in(OrgMemberRole::getMemberId, memberIds)
        );
        Map<Long, List<SysRole>> memberRolesMap = loadRolesByMember(assignments);

        List<OrgSummaryDTO> summaries = new ArrayList<>();
        for (OrgMember member : members) {
            SysOrganization org = orgMap.get(member.getOrgId());
            if (org == null) {
                continue;
            }
            List<SysRole> roles = memberRolesMap.getOrDefault(member.getId(), Collections.emptyList());
            Set<String> roleCodes = roles.stream()
                    .map(SysRole::getRoleCode)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            List<String> roleNames = roles.stream()
                    .map(SysRole::getRoleName)
                    .toList();
            boolean isDefault = defaultOrgId != null && defaultOrgId.equals(org.getId());

            String logoUrl = (storageGateway != null && StringUtils.hasText(org.getLogoObjectKey()))
                    ? storageGateway.resolvePublicUrl(org.getLogoObjectKey())
                    : null;
            summaries.add(OrgSummaryDTO.builder()
                    .orgId(org.getId())
                    .orgName(org.getOrgName())
                    .logoUrl(logoUrl)
                    .unifiedSocialCreditCode(org.getUnifiedSocialCreditCode())
                    .orgStatus(org.getStatus())
                    .memberId(member.getId())
                    .deptId(member.getDeptId())
                    .deptName(member.getDeptId() != null ? deptNameMap.get(member.getDeptId()) : null)
                    .employeeNo(member.getEmployeeNo())
                    .memberStatus(member.getMemberStatus())
                    .roleCodes(roleCodes)
                    .roleNames(roleNames)
                    .isDefault(isDefault)
                    .pendingSignCount(pendingSignMap.getOrDefault(org.getId(), 0L))
                    .joinedAt(member.getJoinedAt())
                    .leftAt(member.getLeftAt())
                    .build());
        }

        if (sortDefaultFirst) {
            summaries.sort(Comparator
                    .comparing((OrgSummaryDTO item) -> !Boolean.TRUE.equals(item.getIsDefault()))
                    .thenComparing(OrgSummaryDTO::getOrgId));
        }
        return summaries;
    }

    /**
     * Load department names indexed by department ID.
     */
    private Map<Long, String> loadDepartmentNames(Set<Long> deptIds) {
        if (deptIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SysDepartment> depts = departmentMapper.selectList(
                new LambdaQueryWrapper<SysDepartment>()
                        .select(SysDepartment::getId, SysDepartment::getDeptName)
                        .in(SysDepartment::getId, deptIds)
        );
        if (depts == null || depts.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> map = new HashMap<>();
        for (SysDepartment dept : depts) {
            map.put(dept.getId(), dept.getDeptName());
        }
        return map;
    }

    /**
     * Group enabled role definitions by member ID.
     */
    private Map<Long, List<SysRole>> loadRolesByMember(List<OrgMemberRole> assignments) {
        if (assignments == null || assignments.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> roleIds = assignments.stream()
                .map(OrgMemberRole::getRoleId)
                .collect(Collectors.toSet());
        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .in(SysRole::getId, roleIds)
                        .eq(SysRole::getStatus, CommonConstants.STATUS_ENABLED)
        );
        if (roles == null || roles.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, SysRole> roleMap = new HashMap<>();
        for (SysRole role : roles) {
            roleMap.put(role.getId(), role);
        }

        Map<Long, List<SysRole>> result = new HashMap<>();
        for (OrgMemberRole assignment : assignments) {
            SysRole role = roleMap.get(assignment.getRoleId());
            if (role == null) {
                continue;
            }
            if (role.getOrgId() != null && !role.getOrgId().equals(assignment.getOrgId())) {
                continue;
            }
            result.computeIfAbsent(assignment.getMemberId(), k -> new ArrayList<>()).add(role);
        }
        return result;
    }

    /**
     * Deserialize a cached ContextData snapshot if present and valid.
     */
    private OrgContext.ContextData readCachedContext(String cacheKey) {
        String json = cacheSupportService.get(cacheKey);
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            CachedContext snapshot = objectMapper.readValue(json, CachedContext.class);
            Set<String> roleCodes = snapshot.roleCodes() == null
                    ? Collections.emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(snapshot.roleCodes()));
            Set<String> permissions = snapshot.permissions() == null
                    ? Collections.emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(snapshot.permissions()));
            return OrgContext.ContextData.builder()
                    .orgId(snapshot.orgId())
                    .orgName(snapshot.orgName())
                    .orgEnabled(snapshot.orgEnabled())
                    .memberId(snapshot.memberId())
                    .deptId(snapshot.deptId())
                    .memberStatus(snapshot.memberStatus())
                    .roleCodes(roleCodes)
                    .permissions(permissions)
                    .build();
        } catch (Exception ex) {
            log.warn("Failed to deserialize org permission cache for key={}", cacheKey, ex);
            cacheSupportService.delete(cacheKey);
            return null;
        }
    }

    /**
     * Serialize and store a ContextData snapshot in cache with a short TTL.
     */
    private void writeCachedContext(String cacheKey, OrgContext.ContextData data) {
        try {
            CachedContext snapshot = new CachedContext(
                    data.getOrgId(),
                    data.getOrgName(),
                    data.isOrgEnabled(),
                    data.getMemberId(),
                    data.getDeptId(),
                    data.getMemberStatus(),
                    new ArrayList<>(data.getRoleCodes()),
                    new ArrayList<>(data.getPermissions())
            );
            String json = objectMapper.writeValueAsString(snapshot);
            cacheSupportService.set(cacheKey, json, ORG_PERM_CACHE_TTL_SECONDS);
        } catch (Exception ex) {
            log.warn("Failed to serialize org permission cache for key={}", cacheKey, ex);
        }
    }

    /**
     * Jackson-friendly immutable payload stored in org permission cache.
     */
    private record CachedContext(
            Long orgId,
            String orgName,
            boolean orgEnabled,
            Long memberId,
            Long deptId,
            String memberStatus,
            List<String> roleCodes,
            List<String> permissions
    ) {
    }
}
