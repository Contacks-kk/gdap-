package com.lxr.gdap.module.personal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.contract.service.ContractStorageService;
import com.lxr.gdap.module.org.dto.OrgSealDTO;
import com.lxr.gdap.module.org.dto.SealCreateRequest;
import com.lxr.gdap.module.org.entity.OrgSeal;
import com.lxr.gdap.module.org.mapper.OrgSealMapper;
import com.lxr.gdap.module.org.service.OrgSealService;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Personal electronic seal and handwritten signature management service isolated by owner user ID.
 */
@Slf4j
@Service
public class PersonalSealService {

    private static final int MAX_SEAL_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SEAL_NAME_LENGTH = 64;
    private static final Set<String> VALID_SEAL_TYPES = Set.of(
            ContractWorkflowConstants.SEAL_TYPE_PERSONAL_SIGN,
            ContractWorkflowConstants.SEAL_TYPE_OFFICIAL,
            ContractWorkflowConstants.SEAL_TYPE_CONTRACT,
            ContractWorkflowConstants.SEAL_TYPE_LEGAL_REP
    );
    private static final Set<String> VALID_SOURCE_TYPES = Set.of(
            ContractWorkflowConstants.SEAL_SOURCE_UPLOAD,
            ContractWorkflowConstants.SEAL_SOURCE_HANDWRITTEN
    );

    private final OrgSealMapper sealMapper;
    private final ContractStorageService storageService;

    /**
     * Construct personal seal management service.
     */
    public PersonalSealService(
            OrgSealMapper sealMapper,
            ContractStorageService storageService
    ) {
        this.sealMapper     = sealMapper;
        this.storageService = storageService;
    }

    /**
     * List personal seals and handwritten signatures owned by the given user.
     */
    public List<OrgSealDTO> listSeals(Long userId) {
        requireUserId(userId);
        List<OrgSeal> seals = sealMapper.selectList(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(OrgSeal::getOrgId)
                        .eq(OrgSeal::getOwnerUserId, userId)
                        .eq(OrgSeal::getDeleted, CommonConstants.DELETED_NO)
                        .orderByDesc(OrgSeal::getCreatedAt)
                        .orderByDesc(OrgSeal::getId)
                        .last(CommonConstants.LIMIT_MAX_LIST_SQL)
        );
        if (seals == null || seals.isEmpty()) {
            return Collections.emptyList();
        }

        List<OrgSealDTO> result = new ArrayList<>(seals.size());
        for (OrgSeal seal : seals) {
            result.add(toDto(seal));
        }
        return result;
    }

    /**
     * Create a personal seal or handwritten signature from a JSON base64-encoded image payload.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO createSealFromBase64(Long userId, SealCreateRequest request) {
        requireUserId(userId);
        if (request == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal creation request is required");
        }
        byte[] imageBytes = decodeBase64Image(request.getImageBase64());
        return persistSeal(userId, request.getSealName(), request.getSealType(), request.getSourceType(), imageBytes);
    }

    /**
     * Create a personal seal or handwritten signature from an uploaded multipart image file.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO createSealFromMultipart(
            Long userId,
            String sealName,
            String sealType,
            String sourceType,
            MultipartFile file
    ) {
        requireUserId(userId);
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
        return persistSeal(userId, sealName, sealType, sourceType, imageBytes);
    }

    /**
     * Read authenticated image bytes for a personal seal or signature owned by the given user.
     */
    public OrgSealService.SealImagePayload getSealImage(Long userId, Long sealId) {
        OrgSeal seal = requireOwnedSeal(userId, sealId);
        if (!StringUtils.hasText(seal.getImagePath())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Personal seal image not found: " + sealId);
        }

        byte[] bytes = storageService.readOptionalBytes(seal.getImagePath());
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Personal seal image asset missing: " + sealId);
        }
        String contentType = ImageAssetValidator.contentTypeByFileName(seal.getImagePath());
        return new OrgSealService.SealImagePayload(bytes, contentType);
    }

    /**
     * Enable or disable a personal seal or signature owned by the given user.
     */
    @Transactional(rollbackFor = Exception.class)
    public OrgSealDTO updateSealStatus(Long userId, Long sealId, Integer status) {
        if (!Objects.equals(status, 0) && !Objects.equals(status, 1)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Seal status must be 0 or 1");
        }
        OrgSeal seal = requireOwnedSeal(userId, sealId);

        // Enforce scope, null org, owner, and undeleted predicates in the update statement
        LocalDateTime now = LocalDateTime.now();
        int updated = sealMapper.update(
                null,
                new LambdaUpdateWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, seal.getId())
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(OrgSeal::getOrgId)
                        .eq(OrgSeal::getOwnerUserId, userId)
                        .eq(OrgSeal::getDeleted, CommonConstants.DELETED_NO)
                        .set(OrgSeal::getStatus, status)
                        .set(OrgSeal::getUpdatedAt, now)
        );
        if (updated == 0) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Personal seal not found: " + sealId);
        }
        seal.setStatus(status);
        seal.setUpdatedAt(now);
        return toDto(seal);
    }

    /**
     * Logically delete a personal seal or signature owned by the given user.
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteSeal(Long userId, Long sealId) {
        OrgSeal seal = requireOwnedSeal(userId, sealId);
        sealMapper.deleteById(seal.getId());
    }

    /**
     * Validate metadata and image bytes, store asset under user-scoped path, and insert personal seal row.
     */
    private OrgSealDTO persistSeal(
            Long userId,
            String sealName,
            String sealType,
            String sourceType,
            byte[] imageBytes
    ) {
        if (!StringUtils.hasText(sealName)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "sealName is required");
        }
        String trimmedName = sealName.trim();
        if (trimmedName.length() > MAX_SEAL_NAME_LENGTH) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "sealName length must not exceed 64");
        }

        // Normalize and validate seal type and source type against personal allow-lists
        String normalizedType = normalizeSealType(sealType);
        String normalizedSourceType = normalizeSourceType(sourceType);

        // Validate magic bytes and persist image under the user-scoped private path
        ImageAssetValidator.DetectedImage detected = ImageAssetValidator.validate(
                imageBytes,
                MAX_SEAL_IMAGE_BYTES,
                "seal image"
        );
        String filename = UUID.randomUUID().toString().replace("-", "") + detected.extension();
        String storageRef = storageService.writePersonalSealImageRef(
                userId,
                filename,
                imageBytes,
                detected.contentType()
        );

        LocalDateTime now = LocalDateTime.now();
        OrgSeal seal = new OrgSeal();
        seal.setScopeType(ContractWorkflowConstants.SCOPE_PERSONAL);
        seal.setOrgId(null);
        seal.setOwnerUserId(userId);
        seal.setSealName(trimmedName);
        seal.setSealType(normalizedType);
        seal.setSourceType(normalizedSourceType);
        seal.setImagePath(storageRef);
        seal.setCustodianMemberId(null);
        seal.setStatus(CommonConstants.STATUS_ENABLED);
        seal.setCreatedAt(now);
        seal.setUpdatedAt(now);
        seal.setDeleted(CommonConstants.DELETED_NO);
        try {
            sealMapper.insert(seal);
        } catch (RuntimeException ex) {
            storageService.deleteQuietlyIfExists(storageRef);
            throw ex;
        }
        return toDto(seal);
    }

    /**
     * Load an undeleted personal seal strictly belonging to the specified owner user.
     */
    private OrgSeal requireOwnedSeal(Long userId, Long sealId) {
        requireUserId(userId);
        if (sealId == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "sealId is required");
        }
        OrgSeal seal = sealMapper.selectOne(
                new LambdaQueryWrapper<OrgSeal>()
                        .eq(OrgSeal::getId, sealId)
                        .eq(OrgSeal::getScopeType, ContractWorkflowConstants.SCOPE_PERSONAL)
                        .isNull(OrgSeal::getOrgId)
                        .eq(OrgSeal::getOwnerUserId, userId)
                        .eq(OrgSeal::getDeleted, CommonConstants.DELETED_NO)
                        .last(CommonConstants.LIMIT_ONE_SQL)
        );
        if (seal == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Personal seal not found: " + sealId);
        }
        return seal;
    }

    /**
     * Ensure the authenticated owner user ID is present.
     */
    private void requireUserId(Long userId) {
        if (userId == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Authenticated user is required");
        }
    }

    /**
     * Normalize and validate personal seal type, defaulting to PERSONAL_SIGN.
     */
    private String normalizeSealType(String sealType) {
        if (!StringUtils.hasText(sealType)) {
            return ContractWorkflowConstants.SEAL_TYPE_PERSONAL_SIGN;
        }
        String normalized = sealType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_SEAL_TYPES.contains(normalized)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "Unsupported sealType: " + normalized);
        }
        return normalized;
    }

    /**
     * Normalize and validate personal seal source type, defaulting to UPLOAD.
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
     * Map a personal OrgSeal entity to OrgSealDTO without organization metadata.
     */
    private OrgSealDTO toDto(OrgSeal seal) {
        return OrgSealDTO.builder()
                .id(seal.getId())
                .scopeType(seal.getScopeType())
                .orgId(null)
                .ownerUserId(seal.getOwnerUserId())
                .sealName(seal.getSealName())
                .sealType(seal.getSealType())
                .sourceType(seal.getSourceType())
                .imagePath(seal.getImagePath())
                .custodianMemberId(null)
                .custodianName(null)
                .status(seal.getStatus())
                .createdAt(seal.getCreatedAt())
                .updatedAt(seal.getUpdatedAt())
                .build();
    }
}
