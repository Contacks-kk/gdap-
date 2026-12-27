package com.lxr.gdap.module.org.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.org.dto.OrgRoleDTO;
import com.lxr.gdap.module.org.dto.RoleCreateRequest;
import com.lxr.gdap.module.org.dto.RolePermissionsUpdateRequest;
import com.lxr.gdap.module.org.entity.SysPermission;
import com.lxr.gdap.module.org.entity.SysRole;
import com.lxr.gdap.module.org.entity.SysRolePermission;
import com.lxr.gdap.module.org.mapper.SysPermissionMapper;
import com.lxr.gdap.module.org.mapper.SysRoleMapper;
import com.lxr.gdap.module.org.mapper.SysRolePermissionMapper;
import com.lxr.gdap.security.OrgAccessService;
import com.lxr.gdap.security.OrgContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * RBAC service managing permission dictionary lookup, system preset visibility, and custom org roles.
 */
@Service
public class OrgRoleService {

    private final SysPermissionMapper permissionMapper;
    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final OrgAccessService orgAccessService;

    /**
     * Construct organization role service.
     */
    public OrgRoleService(
            SysPermissionMapper permissionMapper,
            SysRoleMapper roleMapper,
            SysRolePermissionMapper rolePermissionMapper,
            OrgAccessService orgAccessService
    ) {
        this.permissionMapper     = permissionMapper;
        this.roleMapper           = roleMapper;
        this.rolePermissionMapper = rolePermissionMapper;
        this.orgAccessService     = orgAccessService;
    }

    /**
     * List all system permission dictionary entries ordered by module and ID.
     */
    public List<SysPermission> listPermissions() {
        List<SysPermission> permissions = permissionMapper.selectList(
                new LambdaQueryWrapper<SysPermission>()
                        .orderByAsc(SysPermission::getModuleName)
                        .orderByAsc(SysPermission::getId)
        );
        return permissions != null ? permissions : Collections.emptyList();
    }

    /**
     * List platform preset roles and custom roles belonging to the active organization.
     */
    public List<OrgRoleDTO> listRoles() {
        Long orgId = OrgContext.requireOrgId();
        List<SysRole> roles = roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>()
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
                        .orderByDesc(SysRole::getIsSystem)
                        .orderByAsc(SysRole::getId)
        );
        if (roles == null || roles.isEmpty()) {
            return Collections.emptyList();
        }
        return buildRoleDTOs(roles);
    }

    /**
     * Create a custom role scoped to the active organization with validated permission bindings.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgRoleDTO createRole(RoleCreateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        String roleCode = request.getRoleCode().trim().toUpperCase(Locale.ROOT);

        // Reject duplicates against both system preset roles and current organization roles
        Long duplicateCount = roleMapper.selectCount(
                new LambdaQueryWrapper<SysRole>()
                        .eq(SysRole::getRoleCode, roleCode)
                        .and(w -> w.isNull(SysRole::getOrgId).or().eq(SysRole::getOrgId, orgId))
        );
        if (duplicateCount != null && duplicateCount > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Role code already exists: " + roleCode);
        }

        // Validate optional initial permissions exist
        List<SysPermission> validatedPerms = validatePermissions(request.getPermissionIds());

        // Persist custom role entity
        LocalDateTime now = LocalDateTime.now();
        SysRole role = new SysRole();
        role.setOrgId(orgId);
        role.setRoleCode(roleCode);
        role.setRoleName(request.getRoleName().trim());
        role.setDescription(StringUtils.hasText(request.getDescription()) ? request.getDescription().trim() : null);
        role.setIsSystem(CommonConstants.FLAG_NO);
        role.setStatus(CommonConstants.STATUS_ENABLED);
        role.setCreatedAt(now);
        role.setUpdatedAt(now);
        roleMapper.insert(role);

        insertRolePermissions(role.getId(), validatedPerms, now);
        return buildRoleDTOs(List.of(role)).get(0);
    }

    /**
     * Replace permission bindings on an organization custom role and evict org member caches.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgRoleDTO updateRolePermissions(Long roleId, RolePermissionsUpdateRequest request) {
        Long orgId = OrgContext.requireOrgId();
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Role not found: " + roleId);
        }

        // Protect platform preset roles from direct mutation
        if (Objects.equals(CommonConstants.FLAG_YES, role.getIsSystem()) || role.getOrgId() == null) {
            throw new BusinessException(ResultCode.FORBIDDEN, "System preset roles cannot be modified directly");
        }

        // Enforce strict tenant isolation for custom roles
        if (!orgId.equals(role.getOrgId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Role not found in organization: " + roleId);
        }

        List<SysPermission> validatedPerms = validatePermissions(request.getPermissionIds());
        LocalDateTime now = LocalDateTime.now();

        // Replace role-permission bindings atomically
        rolePermissionMapper.delete(
                new LambdaQueryWrapper<SysRolePermission>()
                        .eq(SysRolePermission::getRoleId, roleId)
        );
        insertRolePermissions(roleId, validatedPerms, now);
        role.setUpdatedAt(now);
        roleMapper.updateById(role);

        // Evict permission cache for all members of this organization
        orgAccessService.evictOrgAllMemberCaches(orgId);
        return buildRoleDTOs(List.of(role)).get(0);
    }

    /**
     * Validate that every provided permission ID exists in sys_permission.
     */
    private List<SysPermission> validatePermissions(List<Long> permissionIds) {
        if (permissionIds == null || permissionIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> uniqueIds = permissionIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (uniqueIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<SysPermission> found = permissionMapper.selectList(
                new LambdaQueryWrapper<SysPermission>()
                        .in(SysPermission::getId, uniqueIds)
                        .orderByAsc(SysPermission::getId)
        );
        if (found == null || found.size() != uniqueIds.size()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "One or more permissionIds do not exist");
        }
        return found;
    }

    /**
     * Persist deduplicated sys_role_permission bindings for a role.
     */
    private void insertRolePermissions(Long roleId, List<SysPermission> permissions, LocalDateTime now) {
        for (SysPermission perm : permissions) {
            SysRolePermission binding = new SysRolePermission();
            binding.setRoleId(roleId);
            binding.setPermissionId(perm.getId());
            binding.setCreatedAt(now);
            rolePermissionMapper.insert(binding);
        }
    }

    /**
     * Enrich role entities with assigned permission IDs and permission codes.
     */
    private List<OrgRoleDTO> buildRoleDTOs(List<SysRole> roles) {
        List<Long> roleIds = roles.stream()
                .map(SysRole::getId)
                .toList();
        List<SysRolePermission> bindings = rolePermissionMapper.selectList(
                new LambdaQueryWrapper<SysRolePermission>()
                        .in(SysRolePermission::getRoleId, roleIds)
        );
        Map<Long, List<SysPermission>> permsByRole = loadPermissionsByRole(bindings);

        List<OrgRoleDTO> result = new ArrayList<>();
        for (SysRole role : roles) {
            List<SysPermission> perms = permsByRole.getOrDefault(role.getId(), Collections.emptyList());
            result.add(OrgRoleDTO.builder()
                    .id(role.getId())
                    .orgId(role.getOrgId())
                    .roleCode(role.getRoleCode())
                    .roleName(role.getRoleName())
                    .description(role.getDescription())
                    .isSystem(role.getIsSystem())
                    .status(role.getStatus())
                    .permissionIds(perms.stream().map(SysPermission::getId).toList())
                    .permissionCodes(perms.stream().map(SysPermission::getPermCode).toList())
                    .createdAt(role.getCreatedAt())
                    .updatedAt(role.getUpdatedAt())
                    .build());
        }
        return result;
    }

    /**
     * Group permission dictionary entries by role ID.
     */
    private Map<Long, List<SysPermission>> loadPermissionsByRole(List<SysRolePermission> bindings) {
        if (bindings == null || bindings.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> permIds = bindings.stream()
                .map(SysRolePermission::getPermissionId)
                .collect(Collectors.toSet());
        List<SysPermission> permissions = permissionMapper.selectList(
                new LambdaQueryWrapper<SysPermission>()
                        .in(SysPermission::getId, permIds)
                        .orderByAsc(SysPermission::getId)
        );
        Map<Long, SysPermission> permMap = new HashMap<>();
        if (permissions != null) {
            for (SysPermission perm : permissions) {
                permMap.put(perm.getId(), perm);
            }
        }
        Map<Long, List<SysPermission>> grouped = new HashMap<>();
        for (SysRolePermission binding : bindings) {
            SysPermission perm = permMap.get(binding.getPermissionId());
            if (perm != null) {
                grouped.computeIfAbsent(binding.getRoleId(), k -> new ArrayList<>()).add(perm);
            }
        }
        return grouped;
    }
}
