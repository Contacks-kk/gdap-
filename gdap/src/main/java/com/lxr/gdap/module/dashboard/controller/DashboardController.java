package com.lxr.gdap.module.dashboard.controller;

import com.lxr.gdap.common.api.Result;
import com.lxr.gdap.common.constant.PermissionConstants;
import com.lxr.gdap.module.dashboard.dto.DashboardSummaryResponse;
import com.lxr.gdap.module.dashboard.service.DashboardService;
import com.lxr.gdap.security.RequireOrgPerm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing tenant-isolated operational KPI dashboard metrics.
 */
@Tag(name = "Dashboard", description = "Organization statistics and blockchain latency overview")
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    /**
     * Construct dashboard controller.
     */
    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    /**
     * Return cached overview KPIs scoped strictly to the active organization.
     */
    @Operation(summary = "Get organization dashboard summary")
    @RequireOrgPerm(PermissionConstants.DASHBOARD_VIEW)
    @GetMapping("/summary")
    public Result<DashboardSummaryResponse> summary() {
        return Result.ok(dashboardService.getSummary());
    }
}
