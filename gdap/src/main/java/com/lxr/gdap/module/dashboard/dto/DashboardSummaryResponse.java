package com.lxr.gdap.module.dashboard.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Aggregated tenant-scoped operational KPIs for the platform overview dashboard.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DashboardSummaryResponse {

    private Long orgId;
    private long totalContracts;
    private long pendingSealContracts;
    private long pendingSignContracts;
    private long signedContracts;
    private long onChainContracts;
    private long totalAnchoredEvidences;
    private long totalVerifications;
    private long matchedVerifications;
    private long tamperedVerifications;
    private double avgPureChainMs;
    private double avgTotalApiMs;
    private String activeChainMode;
    private boolean redisEnabled;
    private Map<String, Long> contractStatusBreakdown;
}
