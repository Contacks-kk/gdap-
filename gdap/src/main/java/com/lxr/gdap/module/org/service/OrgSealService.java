package com.lxr.gdap.module.org.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.org.dto.OrgSealDTO;
import com.lxr.gdap.module.org.dto.SealCreateRequest;
import com.lxr.gdap.module.org.entity.OrgMember;
import com.lxr.gdap.module.org.entity.OrgSeal;
import com.lxr.gdap.module.org.entity.SysUser;
import com.lxr.gdap.module.org.mapper.OrgMemberMapper;
import com.lxr.gdap.module.org.mapper.OrgSealMapper;
import com.lxr.gdap.module.org.mapper.SysUserMapper;
import com.lxr.gdap.security.OrgContext;
import com.lxr.gdap.storage.ImageAssetValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Organization electronic seal management service with isolated local image storage.
 */
@Slf4j
@Service
public class OrgSealService {

    private static final int MAX_SEAL_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final Set<String> VALID_SEAL_TYPES = Set.of(
            ContractWorkflowConstants.SEAL_TYPE_OFFICIAL,
            ContractWorkflowConstants.SEAL_TYPE_CONTRACT,
            ContractWorkflowConstants.SEAL_TYPE_LEGAL_REP,
            ContractWorkflowConstants.SEAL_TYPE_PERSONAL_SIGN
    );
    private static final Set<String> VALID_SOURCE_TYPES = Set.of(
            ContractWorkflowConstants.SEAL_SOURCE_UPLOAD,
            ContractWorkflowConstants.SEAL_SOURCE_HANDWRITTEN
    );

    private final OrgSealMapper sealMapper;
    private final OrgMemberMapper memberMapper;
    private final SysUserMapper userMapper;
    private final ContractStorageService storageService;

    /**
     * Construct organization seal service.
     */
    public OrgSealService(
            OrgSealMapper sealMapper,
            OrgMemberMapper memberMapper,
            SysUserMapper userMapper,
            ContractStorageService storageService
    ) {
        this.sealMapper     = sealMapper;
        this.memberMapper   = memberMapper;
        this.userMapper     = userMapper;
        this.storageService = storageService;
    }

    /**
     * List electronic seals belonging to the active organization.
     */
    public List<OrgSealDTO> listSeals() {
        Long orgId = OrgContext.requireOrgId();
        List<OrgSeal> seals = sealMapper.selectList(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getOrgId, orgId)
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .orderByAsc(OrgSeal::getId)
                        .last(CommonConstants.LIMIT_MAX_LIST_SQL)
        );
        if (seals == null || seals.isEmpty()) {
            return Collections.emptyList();
        }
        return enrichSeals(orgId, seals);
    }

    /**
     * Create an organization seal from an uploaded multipart image file.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO createSealFromMultipart(
            String sealName,
            String sealType,
            String sourceType,
            Long custodianMemberId,
            MultipartFile file
    ) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal image file is required");
        }
        if (file.getSize() > MAX_SEAL_IMAGE_BYTES) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal image must not exceed 5MB");
        }
        byte[] imageBytes;
        try {
            imageBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Failed to read seal image file");
        }
        return persistSeal(sealName, sealType, sourceType, custodianMemberId, imageBytes);
    }

    /**
     * Create an organization seal from a JSON base64-encoded image payload.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO createSealFromBase64(SealCreateRequest request) {
        byte[] imageBytes = decodeBase64Image(request.getImageBase64());
        return persistSeal(
                request.getSealName(),
                request.getSealType(),
                request.getSourceType(),
                request.getCustodianMemberId(),
                imageBytes
        );
    }

    /**
     * Enable or disable an electronic seal strictly scoped to the active organization.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO updateSealStatus(Long sealId, Integer status) {
        Long orgId = OrgContext.requireOrgId();
        if (!Objects.equals(status, 0) && !Objects.equals(status, 1)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal status must be 0 or 1");
        }

        OrgSeal seal = sealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, sealId)
                        .eq(OrgSeal::getOrgId, orgId)
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (seal == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Seal not found in organization: " + sealId);
        }

        // Persist updated enabled status scoped to the active organization
        seal.setStatus(status);
        seal.setUpdatedAt(LocalDateTime.now());
        sealMapper.updateById(seal);
        return enrichSeals(orgId, List.of(seal)).get(0);
    }

    /**
     * Read authenticated seal image bytes strictly belonging to the active organization.
     */
    public SealImagePayload getSealImage(Long sealId) {
        Long orgId = OrgContext.requireOrgId();
        OrgSeal seal = sealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, sealId)
                        .eq(OrgSeal::getOrgId, orgId)
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (seal == null || !StringUtils.hasText(seal.getImagePath())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Seal image not found: " + sealId);
        }

        byte[] bytes = storageService.readOptionalBytes(seal.getImagePath());
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Seal image asset missing: " + sealId);
        }
        String contentType = ImageAssetValidator.contentTypeByFileName(seal.getImagePath());
        return new SealImagePayload(bytes, contentType);
    }

    /**
     * Validate seal metadata, persist image bytes under org-isolated storage, and insert record.
     */
    private OrgSealDTO persistSeal(
            String sealName,
            String sealType,
            String sourceType,
            Long custodianMemberId,
            byte[] imageBytes
    ) {
        Long orgId = OrgContext.requireOrgId();
        if (!StringUtils.hasText(sealName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "sealName is required");
        }

        String normalizedType = StringUtils.hasText(sealType)
                ? sealType.trim().toUpperCase(Locale.ROOT)
                : ContractWorkflowConstants.SEAL_TYPE_OFFICIAL;
        if (!VALID_SEAL_TYPES.contains(normalizedType)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported sealType: " + normalizedType);
        }

        // Normalize and validate seal image source type
        String normalizedSourceType = normalizeSourceType(sourceType);

        // Validate optional custodian belongs to the active organization
        if (custodianMemberId != null) {
            OrgMember custodian = memberMapper.selectOne(
                    new LambdaQueryWrapper<OrgMember>()
                            .eq(OrgMember::getId, custodianMemberId)
                            .eq(OrgMember::getOrgId, orgId)
                            .last(CommonConstants.LIMIT_ONE_SQL)
            );
            if (custodian == null) {
                throw new BusinessException(
                        ResultCode.NOT_FOUND,
                        "Custodian member not found in organization: " + custodianMemberId
                );
            }
        }

        // Validate magic bytes and persist image via active storage gateway (S3 or local)
        ImageAssetValidator.DetectedImage detected = ImageAssetValidator.validate(
                imageBytes,
                MAX_SEAL_IMAGE_BYTES,
                "seal image"
        );
        String filename = UUID.randomUUID().toString().replace("-", "") + detected.extension();
        String storageRef = storageService.writeSealImageRef(orgId, filename, imageBytes, detected.contentType());

        LocalDateTime now = LocalDateTime.now();
        OrgSeal seal = new OrgSeal();
        seal.setScopeType(ContractWorkflowConstants.SCOPE_ORG);
        seal.setOrgId(orgId);
        seal.setOwnerUserId(null);
        seal.setSealName(sealName.trim());
        seal.setSealType(normalizedType);
        seal.setSourceType(normalizedSourceType);
        seal.setImagePath(storageRef);
        seal.setCustodianMemberId(custodianMemberId);
        seal.setStatus(CommonConstants.STATUS_ENABLED);
        seal.setCreatedAt(now);
        seal.setUpdatedAt(now);
        seal.setDeleted(CommonConstants.DELETED_NO);
        sealMapper.insert(seal);
        return enrichSeals(orgId, List.of(seal)).get(0);
    }

    /**
     * Normalize and validate seal image source type, defaulting to UPLOAD.
     */
    private String normalizeSourceType(String sourceType) {
        if (!StringUtils.hasText(sourceType)) {
            return ContractWorkflowConstants.SEAL_SOURCE_UPLOAD;
        }
        String normalized = sourceType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_SOURCE_TYPES.contains(normalized)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported sourceType: " + normalized);
        }
        return normalized;
    }

    /**
     * Decode raw or data-URI base64 seal image bytes and enforce maximum size.
     */
    private byte[] decodeBase64Image(String rawBase64) {
        if (!StringUtils.hasText(rawBase64)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "imageBase64 is required");
        }
        String payload = rawBase64.trim();
        int commaIndex = payload.indexOf(',');
        if (payload.startsWith("data:") && commaIndex > 0) {
            payload = payload.substring(commaIndex + 1);
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(payload);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Invalid base64 image payload");
        }
        if (decoded.length == 0 || decoded.length > MAX_SEAL_IMAGE_BYTES) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal image size must be between 1 byte and 5MB");
        }
        return decoded;
    }

    /**
     * Binary seal image payload paired with validated HTTP content type.
     */
    public record SealImagePayload(byte[] bytes, String contentType) {
    }

    /**
     * Enrich OrgSeal entities with custodian display names using batch queries.
     */
    private List<OrgSealDTO> enrichSeals(Long orgId, List<OrgSeal> seals) {
        Set<Long> custodianIds = seals.stream()
                .map(OrgSeal::getCustodianMemberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> custodianNames = new HashMap<>();
        if (!custodianIds.isEmpty()) {
            List<OrgMember> members = memberMapper.selectList(
                    new LambdaQueryWrapper<OrgMember>()
                            .eq(OrgMember::getOrgId, orgId)
                            .in(OrgMember::getId, custodianIds)
            );
            if (members != null && !members.isEmpty()) {
                Set<Long> userIds = members.stream()
                        .map(OrgMember::getUserId)
                        .collect(Collectors.toSet());
                List<SysUser> users = userMapper.selectList(
                        new LambdaQueryWrapper<SysUser>()
                                .select(SysUser::getId, SysUser::getRealName)
                                .in(SysUser::getId, userIds)
                );
                Map<Long, String> userNameMap = new HashMap<>();
                if (users != null) {
                    for (SysUser user : users) {
                        userNameMap.put(user.getId(), user.getRealName());
                    }
                }
                for (OrgMember member : members) {
                    custodianNames.put(member.getId(), userNameMap.get(member.getUserId()));
                }
            }
        }

        List<OrgSealDTO> result = new ArrayList<>();
        for (OrgSeal seal : seals) {
            result.add(OrgSealDTO.builder()
                    .id(seal.getId())
                    .scopeType(seal.getScopeType())
                    .orgId(seal.getOrgId())
                    .ownerUserId(seal.getOwnerUserId())
                    .sealName(seal.getSealName())
                    .sealType(seal.getSealType())
                    .sourceType(seal.getSourceType())
                    .imagePath(seal.getImagePath())
                    .custodianMemberId(seal.getCustodianMemberId())
                    .custodianName(
                            seal.getCustodianMemberId() != null
                                    ? custodianNames.get(seal.getCustodianMemberId())
                                    : null
                    )
                    .status(seal.getStatus())
                    .createdAt(seal.getCreatedAt())
                    .updatedAt(seal.getUpdatedAt())
                    .build());
        }
        return result;
    }
}
