package com.lxr.gdap.module.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.constant.SecurityConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.auth.dto.CurrentContextResponse;
import com.lxr.gdap.module.auth.dto.LoginRequest;
import com.lxr.gdap.module.auth.dto.LoginResponse;
import com.lxr.gdap.module.auth.dto.MyOrgsResponse;
import com.lxr.gdap.module.auth.dto.RegisterRequest;
import com.lxr.gdap.module.auth.dto.UserProfileResponse;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.org.dto.OrgSummaryDTO;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.security.JwtTokenProvider;
import com.lxr.gdap.security.LoginUser;
import com.lxr.gdap.security.OrgAccessService;
import com.lxr.gdap.security.OrgContext;
import com.lxr.gdap.storage.ImageAssetValidator;
import io.jsonwebtoken.Claims;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Global authentication service handling login, registration, logout, default organization, and context lookup.
 */
@Service
public class AuthService {

    private static final int MAX_AVATAR_BYTES = 2 * 1024 * 1024;

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final CacheSupportService cacheSupportService;
    private final OrgAccessService orgAccessService;
    private final GdapProperties properties;
    private ContractStorageService storageService;

    /**
     * Construct authentication service wired with object storage facade.
     */
    @Autowired
    public AuthService(
            SysUserMapper sysUserMapper,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            CacheSupportService cacheSupportService,
            OrgAccessService orgAccessService,
            GdapProperties properties,
            ContractStorageService storageService
    ) {
        this(
                sysUserMapper,
                passwordEncoder,
                jwtTokenProvider,
                cacheSupportService,
                orgAccessService,
                properties
        );
        this.storageService = storageService;
    }

    /**
     * Backward-compatible constructor for standalone unit tests without avatar storage.
     */
    public AuthService(
            SysUserMapper sysUserMapper,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            CacheSupportService cacheSupportService,
            OrgAccessService orgAccessService,
            GdapProperties properties
    ) {
        this.sysUserMapper       = sysUserMapper;
        this.passwordEncoder     = passwordEncoder;
        this.jwtTokenProvider    = jwtTokenProvider;
        this.cacheSupportService = cacheSupportService;
        this.orgAccessService    = orgAccessService;
        this.properties          = properties;
    }

    /**
     * Authenticate credentials, issue a global JWT, and return active and historical organization lists.
     */
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse login(LoginRequest request) {
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, request.getUsername().trim())
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (user == null || !Objects.equals(CommonConstants.STATUS_ENABLED, user.getStatus())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Invalid username or disabled account");
        }

        // Verify BCrypt password hash
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Invalid username or password");
        }

        // Update last login timestamp
        LocalDateTime now = LocalDateTime.now();
        sysUserMapper.update(
                null,
                new LambdaUpdateWrapper<SysUser>()
                        .eq(SysUser::getId, user.getId())
                        .set(SysUser::getLastLoginAt, now)
                        .set(SysUser::getUpdatedAt, now)
        );
        user.setLastLoginAt(now);
        user.setUpdatedAt(now);

        // Issue org-agnostic JWT token
        LoginUser loginUser = LoginUser.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .enabled(true)
                .isVerifierEnabled(user.getIsVerifierEnabled())
                .build();
        String token = jwtTokenProvider.generateToken(loginUser);

        // Resolve active/historical organization lists and effective workspace fallback
        List<OrgSummaryDTO> activeOrgs = orgAccessService.listActiveOrgs(user.getId(), user.getDefaultOrgId());
        List<OrgSummaryDTO> historicalOrgs = orgAccessService.listHistoricalOrgs(user.getId());
        String defaultWorkspaceType = normalizeWorkspaceType(user.getDefaultWorkspaceType());
        Long resolvedOrgId = orgAccessService.resolveDefaultOrgId(user.getDefaultOrgId(), activeOrgs);
        String resolvedWorkspaceType = resolveEffectiveWorkspaceType(defaultWorkspaceType, resolvedOrgId, activeOrgs);

        return LoginResponse.builder()
                .accessToken(token)
                .tokenType(SecurityConstants.TOKEN_TYPE_BEARER)
                .expiresInSeconds(properties.getJwt().getExpirationSeconds())
                .user(toProfile(user))
                .defaultOrgId(user.getDefaultOrgId())
                .defaultWorkspaceType(defaultWorkspaceType)
                .resolvedOrgId(resolvedOrgId)
                .resolvedWorkspaceType(resolvedWorkspaceType)
                .activeOrgs(activeOrgs)
                .historicalOrgs(historicalOrgs)
                .build();
    }

    /**
     * Register a universal natural-person account without requiring an organization or fixed role.
     */
    @Transactional(rollbackFor = Exception.class)
    public UserProfileResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();

        // Reject duplicate username
        Long existingCount = sysUserMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)
        );
        if (existingCount != null && existingCount > 0L) {
            throw new BusinessException(ResultCode.CONFLICT, "Username already exists: " + username);
        }

        // Persist global user account
        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setRealName(request.getRealName().trim());
        user.setPhone(normalizeOptional(request.getPhone()));
        user.setEmail(normalizeOptional(request.getEmail()));
        user.setDefaultOrgId(null);
        user.setDefaultWorkspaceType(ContractWorkflowConstants.WORKSPACE_PERSONAL);
        user.setLastActiveOrgId(null);
        user.setIsVerifierEnabled(CommonConstants.FLAG_YES);
        user.setStatus(CommonConstants.STATUS_ENABLED);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        user.setDeleted(CommonConstants.DELETED_NO);
        sysUserMapper.insert(user);

        return toProfile(user);
    }

    /**
     * Revoke the current JWT bearer token by recording its jti into the blacklist cache.
     */
    public void logout(String authorizationHeader) {
        if (!StringUtils.hasText(authorizationHeader)
                || !authorizationHeader.startsWith(SecurityConstants.BEARER_PREFIX)) {
            return;
        }

        // Parse token claims and blacklist remaining TTL
        String token = authorizationHeader.substring(SecurityConstants.BEARER_PREFIX.length()).trim();
        Claims claims = jwtTokenProvider.parseClaims(token);
        long remaining = jwtTokenProvider.getRemainingSeconds(claims);
        cacheSupportService.blacklistJwt(claims.getId(), Math.max(remaining, 1L));
    }

    /**
     * Load global profile details for the specified user ID.
     */
    public UserProfileResponse getProfile(Long userId) {
        SysUser user = requireUser(userId);
        return toProfile(user);
    }

    /**
     * List the current user's active and historical organizations along with default fallback resolution.
     */
    public MyOrgsResponse getMyOrgs(Long userId) {
        SysUser user = requireUser(userId);
        List<OrgSummaryDTO> activeOrgs = orgAccessService.listActiveOrgs(userId, user.getDefaultOrgId());
        List<OrgSummaryDTO> historicalOrgs = orgAccessService.listHistoricalOrgs(userId);
        String defaultWorkspaceType = normalizeWorkspaceType(user.getDefaultWorkspaceType());
        Long resolvedOrgId = orgAccessService.resolveDefaultOrgId(user.getDefaultOrgId(), activeOrgs);
        String resolvedWorkspaceType = resolveEffectiveWorkspaceType(defaultWorkspaceType, resolvedOrgId, activeOrgs);

        return MyOrgsResponse.builder()
                .activeOrgs(activeOrgs)
                .historicalOrgs(historicalOrgs)
                .defaultOrgId(user.getDefaultOrgId())
                .defaultWorkspaceType(defaultWorkspaceType)
                .resolvedOrgId(resolvedOrgId)
                .resolvedWorkspaceType(resolvedWorkspaceType)
                .build();
    }

    /**
     * Persist or clear the user's preferred default organization after verifying active membership.
     */
    @Transactional(rollbackFor = Exception.class)
    public MyOrgsResponse updateDefaultOrg(Long userId, Long orgId) {
        String workspaceType = orgId != null
                ? ContractWorkflowConstants.WORKSPACE_ORG
                : ContractWorkflowConstants.WORKSPACE_ORG;
        return updateDefaultWorkspace(userId, workspaceType, orgId);
    }

    /**
     * Persist the user's preferred default login workspace (PERSONAL or ORG) and optional defaultOrgId.
     */
    @Transactional(rollbackFor = Exception.class)
    public MyOrgsResponse updateDefaultWorkspace(Long userId, String workspaceType, Long orgId) {
        SysUser user = requireUser(userId);
        String normalizedType = normalizeWorkspaceTypeStrict(workspaceType);
        Long targetOrgId = ContractWorkflowConstants.WORKSPACE_PERSONAL.equals(normalizedType)
                ? user.getDefaultOrgId()
                : orgId;

        List<OrgSummaryDTO> activeOrgs = orgAccessService.listActiveOrgs(userId, user.getDefaultOrgId());

        // Validate target organization is an active membership when choosing an org explicitly
        if (ContractWorkflowConstants.WORKSPACE_ORG.equals(normalizedType) && targetOrgId != null) {
            boolean isActiveMember = activeOrgs.stream()
                    .anyMatch(org -> targetOrgId.equals(org.getOrgId()));
            if (!isActiveMember) {
                throw new BusinessException(
                        ResultCode.DEFAULT_ORG_INVALID,
                        "Selected default organization is not an active membership"
                );
            }
        }

        // Persist workspace preference explicitly so null defaultOrgId clears cleanly
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<SysUser> wrapper = new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .set(SysUser::getDefaultWorkspaceType, normalizedType)
                .set(SysUser::getUpdatedAt, now);
        if (ContractWorkflowConstants.WORKSPACE_ORG.equals(normalizedType)) {
            wrapper.set(SysUser::getDefaultOrgId, targetOrgId);
        }
        sysUserMapper.update(null, wrapper);

        List<OrgSummaryDTO> updatedActive = orgAccessService.listActiveOrgs(userId, targetOrgId);
        List<OrgSummaryDTO> historicalOrgs = orgAccessService.listHistoricalOrgs(userId);
        Long resolvedOrgId = orgAccessService.resolveDefaultOrgId(targetOrgId, updatedActive);
        String resolvedWorkspaceType = resolveEffectiveWorkspaceType(normalizedType, resolvedOrgId, updatedActive);

        return MyOrgsResponse.builder()
                .activeOrgs(updatedActive)
                .historicalOrgs(historicalOrgs)
                .defaultOrgId(targetOrgId)
                .defaultWorkspaceType(normalizedType)
                .resolvedOrgId(resolvedOrgId)
                .resolvedWorkspaceType(resolvedWorkspaceType)
                .build();
    }

    /**
     * Return resolved membership, role, and permission context for the requested X-Org-Id header.
     */
    @Transactional(rollbackFor = Exception.class)
    public CurrentContextResponse getCurrentContext(Long userId, String orgIdHeader) {
        if (!StringUtils.hasText(orgIdHeader)) {
            throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id is required");
        }

        // Parse header value strictly
        Long orgId = parsePositiveOrgId(orgIdHeader.trim());
        OrgContext.ContextData contextData = orgAccessService.resolveMemberContext(userId, orgId);
        if (contextData == null) {
            throw new BusinessException(
                    ResultCode.ORG_ACCESS_REVOKED,
                    "User does not belong to the specified organization"
            );
        }

        // Persist last active org when membership is active and organization is enabled
        boolean isActive = ContractWorkflowConstants.MEMBER_STATUS_ACTIVE.equals(contextData.getMemberStatus())
                && contextData.isOrgEnabled();
        if (isActive) {
            SysUser user = requireUser(userId);
            if (!Objects.equals(user.getLastActiveOrgId(), orgId)) {
                sysUserMapper.update(
                        null,
                        new LambdaUpdateWrapper<SysUser>()
                                .eq(SysUser::getId, userId)
                                .set(SysUser::getLastActiveOrgId, orgId)
                                .set(SysUser::getUpdatedAt, LocalDateTime.now())
                );
            }
        }

        List<String> roleNames = orgAccessService.resolveMemberRoleNames(orgId, contextData.getMemberId());
        return CurrentContextResponse.builder()
                .orgId(contextData.getOrgId())
                .orgName(contextData.getOrgName())
                .orgEnabled(contextData.isOrgEnabled())
                .memberId(contextData.getMemberId())
                .deptId(contextData.getDeptId())
                .memberStatus(contextData.getMemberStatus())
                .roleCodes(contextData.getRoleCodes())
                .roleNames(roleNames)
                .permissions(contextData.getPermissions())
                .build();
    }

    /**
     * Load a user record or throw NOT_FOUND.
     */
    private SysUser requireUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "User not found");
        }
        return user;
    }

    /**
     * Parse positive organization ID from X-Org-Id header string.
     */
    private Long parsePositiveOrgId(String rawOrgId) {
        try {
            long parsed = Long.parseLong(rawOrgId);
            if (parsed <= 0L) {
                throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id must be positive");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new BusinessException(ResultCode.ORG_CONTEXT_REQUIRED, "Header X-Org-Id must be a valid number");
        }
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

    /**
     * Upload and replace the authenticated user's public avatar image.
     */
    @Transactional(rollbackFor = Exception.class)
    public UserProfileResponse updateAvatar(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Avatar image file is required");
        }
        if (storageService == null) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Storage service is unavailable");
        }
        byte[] imageBytes;
        try {
            imageBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Failed to read avatar image file");
        }

        ImageAssetValidator.DetectedImage detected = ImageAssetValidator.validate(
                imageBytes,
                MAX_AVATAR_BYTES,
                "avatar image"
        );
        SysUser user = requireUser(userId);
        String oldKey = user.getAvatarObjectKey();
        String fileName = UUID.randomUUID().toString().replace("-", "") + detected.extension();
        String newKey = storageService.writeUserAvatarKey(userId, fileName, imageBytes, detected.contentType());

        // Persist new object key and quietly clean up superseded avatar asset
        LocalDateTime now = LocalDateTime.now();
        sysUserMapper.update(
                null,
                new LambdaUpdateWrapper<SysUser>()
                        .eq(SysUser::getId, userId)
                        .set(SysUser::getAvatarObjectKey, newKey)
                        .set(SysUser::getUpdatedAt, now)
        );
        if (StringUtils.hasText(oldKey) && !oldKey.equals(newKey)) {
            storageService.deletePublicQuietly(oldKey);
        }

        user.setAvatarObjectKey(newKey);
        user.setUpdatedAt(now);
        return toProfile(user);
    }

    /**
     * Normalize stored workspace preference defaulting null or blank values to ORG.
     */
    private String normalizeWorkspaceType(String rawType) {
        if (ContractWorkflowConstants.WORKSPACE_PERSONAL.equalsIgnoreCase(rawType)) {
            return ContractWorkflowConstants.WORKSPACE_PERSONAL;
        }
        return ContractWorkflowConstants.WORKSPACE_ORG;
    }

    /**
     * Validate and normalize explicit workspace preference input from API requests.
     */
    private String normalizeWorkspaceTypeStrict(String rawType) {
        if (!StringUtils.hasText(rawType)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "workspaceType is required (PERSONAL or ORG)");
        }
        String normalized = rawType.trim().toUpperCase();
        if (!ContractWorkflowConstants.WORKSPACE_PERSONAL.equals(normalized)
                && !ContractWorkflowConstants.WORKSPACE_ORG.equals(normalized)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported workspaceType: " + normalized);
        }
        return normalized;
    }

    /**
     * Resolve effective workspace falling back to PERSONAL when user has no active organization.
     */
    private String resolveEffectiveWorkspaceType(
            String defaultWorkspaceType,
            Long resolvedOrgId,
            List<OrgSummaryDTO> activeOrgs
    ) {
        if (ContractWorkflowConstants.WORKSPACE_PERSONAL.equals(defaultWorkspaceType)) {
            return ContractWorkflowConstants.WORKSPACE_PERSONAL;
        }
        if (activeOrgs == null || activeOrgs.isEmpty()) {
            return ContractWorkflowConstants.WORKSPACE_PERSONAL;
        }
        return ContractWorkflowConstants.WORKSPACE_ORG;
    }

    /**
     * Map SysUser entity to global UserProfileResponse DTO.
     */
    private UserProfileResponse toProfile(SysUser user) {
        String avatarUrl = (storageService != null && StringUtils.hasText(user.getAvatarObjectKey()))
                ? storageService.resolvePublicUrl(user.getAvatarObjectKey())
                : null;
        return UserProfileResponse.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .phone(user.getPhone())
                .email(user.getEmail())
                .avatarUrl(avatarUrl)
                .defaultOrgId(user.getDefaultOrgId())
                .defaultWorkspaceType(normalizeWorkspaceType(user.getDefaultWorkspaceType()))
                .lastActiveOrgId(user.getLastActiveOrgId())
                .isVerifierEnabled(user.getIsVerifierEnabled())
                .build();
    }
}
