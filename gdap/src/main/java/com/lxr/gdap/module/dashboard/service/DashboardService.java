package com.lxr.gdap.module.dashboard.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxr.gdap.blockchain.EvidenceChainGateway;
import com.lxr.gdap.common.constant.CacheKeyConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.config.CacheSupportService;
import com.lxr.gdap.config.GdapProperties;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.contract.mapper.LaborContractMapper;
import com.lxr.gdap.module.dashboard.dto.DashboardSummaryResponse;
import com.lxr.gdap.security.OrgContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tenant-isolated dashboard metrics aggregation service with org-scoped short-TTL caching.
 */
@Slf4j
@Service
public class DashboardService {

    private static final int STATUS_MAP_CAPACITY = 12;
    private static final double DECIMAL_ROUND_SCALE = 100.0;

    private final LaborContractMapper contractMapper;
    private final EvidenceChainGateway chainGateway;
    private final CacheSupportService cacheSupportService;
    private final GdapProperties properties;
    private final ObjectMapper objectMapper;

    /**
     * Construct dashboard service with tenant-scoped mapper and cache facade.
     */
    public DashboardService(
            LaborContractMapper contractMapper,
            EvidenceChainGateway chainGateway,
            CacheSupportService cacheSupportService,
            GdapProperties properties,
            ObjectMapper objectMapper
    ) {
        this.contractMapper      = contractMapper;
        this.chainGateway        = chainGateway;
        this.cacheSupportService = cacheSupportService;
        this.properties          = properties;
        this.objectMapper        = objectMapper;
    }

    /**
     * Retrieve aggregated dashboard summary strictly scoped to the active organization.
     */
    public DashboardSummaryResponse getSummary() {
        Long orgId = OrgContext.requireOrgId();
        String cacheKey = CacheKeyConstants.dashboardSummaryKey(orgId);

        String cachedJson = cacheSupportService.get(cacheKey);
        if (cachedJson != null && !cachedJson.isBlank()) {
            try {
                return objectMapper.readValue(cachedJson, DashboardSummaryResponse.class);
            } catch (Exception ex) {
                log.warn("Failed to deserialize cached dashboard summary for orgId={}, recomputing", orgId, ex);
            }
        }

        // Aggregate organization contract status counts using minimal column projection
        List<LaborContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<LaborContract>()
                        .select(LaborContract::getStatus)
                        .eq(LaborContract::getOrgId, orgId)
                        .eq(LaborContract::getScopeType, ContractWorkflowConstants.SCOPE_ORG)
        );
        List<LaborContract> safeContracts = contracts != null ? contracts : Collections.emptyList();
        Map<String, Long> statusBreakdown = LinkedHashMap.newLinkedHashMap(STATUS_MAP_CAPACITY);
        long pendingSeal = 0L;
        long pendingSign = 0L;
        long signed = 0L;
        long onChain = 0L;

        for (LaborContract contract : safeContracts) {
            String status = contract.getStatus() != null
                    ? contract.getStatus()
                    : ContractWorkflowConstants.CONTRACT_STATUS_UNKNOWN;
            statusBreakdown.merge(status, 1L, Long::sum);
            if (ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SEAL.equals(status)) {
                pendingSeal += 1L;
            }
            if (ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SIGN.equals(status)
                    || ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN.equals(status)
                    || ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED.equals(status)) {
                pendingSign += 1L;
            }
            if (ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(status)) {
                signed += 1L;
            }
            if (ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(status)) {
                onChain += 1L;
            }
        }

        // Aggregate confirmed blockchain record metrics strictly within orgId
        Map<String, Object> chainMetrics = contractMapper.selectChainMetricsByOrg(orgId);
        long totalAnchored = extractLong(chainMetrics, "total_count");
        double avgPureChainMs = extractDouble(chainMetrics, "avg_pure_chain_ms");
        double avgTotalApiMs = extractDouble(chainMetrics, "avg_total_api_ms");

        // Aggregate verification counts strictly within orgId
        Map<String, Object> verifyMetrics = contractMapper.selectVerifyMetricsByOrg(orgId);
        long totalVerifies = extractLong(verifyMetrics, "total_count");
        long matchedVerifies = extractLong(verifyMetrics, "matched_count");
        long tamperedVerifies = extractLong(verifyMetrics, "tampered_count");

        DashboardSummaryResponse summary = DashboardSummaryResponse.builder()
                .orgId(orgId)
                .totalContracts(safeContracts.size())
                .pendingSealContracts(pendingSeal)
                .pendingSignContracts(pendingSign)
                .signedContracts(signed)
                .onChainContracts(onChain)
                .totalAnchoredEvidences(totalAnchored)
                .totalVerifications(totalVerifies)
                .matchedVerifications(matchedVerifies)
                .tamperedVerifications(tamperedVerifies)
                .avgPureChainMs(roundTwoDecimals(avgPureChainMs))
                .avgTotalApiMs(roundTwoDecimals(avgTotalApiMs))
                .activeChainMode(chainGateway.getChainMode())
                .redisEnabled(properties.getRedis().isEnabled())
                .contractStatusBreakdown(statusBreakdown)
                .build();

        // Populate org-scoped short-TTL cache
        try {
            cacheSupportService.set(
                    cacheKey,
                    objectMapper.writeValueAsString(summary),
                    properties.getRedis().getDashboardTtlSeconds()
            );
        } catch (Exception ex) {
            log.warn("Failed to cache dashboard summary for orgId={}", orgId, ex);
        }

        return summary;
    }

    /**
     * Extract a numeric count safely from a SQL aggregation map.
     */
    private long extractLong(Map<String, Object> metrics, String key) {
        if (metrics == null || metrics.get(key) == null) {
            return 0L;
        }
        Object value = metrics.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString());
    }

    /**
     * Extract a floating-point average safely from a SQL aggregation map.
     */
    private double extractDouble(Map<String, Object> metrics, String key) {
        if (metrics == null || metrics.get(key) == null) {
            return 0.0;
        }
        Object value = metrics.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return Double.parseDouble(value.toString());
    }

    /**
     * Round floating-point latency metrics to two decimal places.
     */
    private double roundTwoDecimals(double value) {
        return Math.round(value * DECIMAL_ROUND_SCALE) / DECIMAL_ROUND_SCALE;
    }
}
