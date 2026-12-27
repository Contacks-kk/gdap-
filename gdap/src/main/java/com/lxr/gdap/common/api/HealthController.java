package com.lxr.gdap.common.api;

import com.lxr.gdap.blockchain.EvidenceChainGateway;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.config.GdapProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lightweight public health check controller for deployment probes and smoke verification.
 */
@Tag(name = "Health", description = "Service health and runtime mode probe")
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private static final int HEALTH_PAYLOAD_CAPACITY = 6;

    private final EvidenceChainGateway chainGateway;
    private final GdapProperties properties;
    private final Environment environment;

    /**
     * Construct health controller with active gateway and runtime config.
     */
    public HealthController(
            EvidenceChainGateway chainGateway,
            GdapProperties properties,
            Environment environment
    ) {
        this.chainGateway = chainGateway;
        this.properties   = properties;
        this.environment  = environment;
    }

    /**
     * Return service liveness status, active profiles, and blockchain/Redis modes.
     */
    @Operation(summary = "Check backend service health status")
    @GetMapping
    public Result<Map<String, Object>> health() {
        Map<String, Object> payload = new LinkedHashMap<>(HEALTH_PAYLOAD_CAPACITY);
        payload.put("status", CommonConstants.HEALTH_STATUS_UP);
        payload.put("service", CommonConstants.SERVICE_NAME);
        payload.put("profiles", environment.getActiveProfiles());
        payload.put("chainMode", chainGateway.getChainMode());
        payload.put("redisEnabled", properties.getRedis().isEnabled());
        payload.put("serverTime", LocalDateTime.now());
        return Result.ok(payload);
    }
}
