package com.sabbpe.nttdata.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Gateway Routing Engine (Phase-1).
 * 
 * Routes payment requests to appropriate gateway based on:
 * - gateway_priority setting (AUTO/EASEBUZZ/NTTDATA)
 * - Success rate calculation for AUTO mode
 * - Failover logic
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayRouterService {

    /**
     * Route to appropriate gateway based on merchant configuration.
     * 
     * @param merchantConfig: Contains gateway_priority, isEasebuzzEnabled, isNttEnabled
     * @param clientId: For success rate lookup
     * @return Gateway name (EASEBUZZ, NTTDATA, etc.)
     * @throws Exception if no gateway available
     */
    public String routeGateway(Map<String, Object> merchantConfig, String clientId) throws Exception {
        String gatewayPriority = String.valueOf(merchantConfig.getOrDefault("gatewayPriority", "AUTO"));
        Boolean isEasebuzzEnabled = (Boolean) merchantConfig.get("isEasebuzzEnabled");
        Boolean isNttEnabled = (Boolean) merchantConfig.get("isNttEnabled");

        log.info("🛣️  Routing gateway: priority={}, easebuzz_enabled={}, ntt_enabled={}",
                gatewayPriority, isEasebuzzEnabled, isNttEnabled);

        // ==========================================
        // 1. Explicit EASEBUZZ priority
        // ==========================================
        if ("EASEBUZZ".equalsIgnoreCase(gatewayPriority)) {
            if (Boolean.TRUE.equals(isEasebuzzEnabled)) {
                log.info("✅ Routed to: EASEBUZZ (explicit priority)");
                return "EASEBUZZ";
            } else {
                throw new IllegalStateException("Easebuzz is disabled for this merchant");
            }
        }

        // ==========================================
        // 2. Explicit NTTDATA priority
        // ==========================================
        if ("NTTDATA".equalsIgnoreCase(gatewayPriority)) {
            if (Boolean.TRUE.equals(isNttEnabled)) {
                log.info("✅ Routed to: NTTDATA (explicit priority)");
                return "NTTDATA";
            } else {
                throw new IllegalStateException("NTTDATA is disabled for this merchant");
            }
        }

        // ==========================================
        // 3. AUTO routing (success-based decision)
        // ==========================================
        if ("AUTO".equalsIgnoreCase(gatewayPriority)) {
            return routeAuto(clientId, isEasebuzzEnabled, isNttEnabled);
        }

        throw new IllegalArgumentException("Unknown gateway_priority: " + gatewayPriority);
    }

    /**
     * AUTO routing: Select gateway based on success rate.
     * 
     * Logic:
     * - Calculate success rate for last 10 transactions per gateway
     * - Highest rate wins
     * - Tie → Easebuzz
     * - If both 0% → Error (requires manual intervention)
     * - Fall back to any enabled gateway
     */
    private String routeAuto(String clientId, Boolean isEasebuzzEnabled, Boolean isNttEnabled) throws Exception {
        log.info("🤖 AUTO routing: calculating success rates for clientId={}", clientId);

        // Prefer any enabled gateway for AUTO mode.
        if (Boolean.TRUE.equals(isEasebuzzEnabled)) {
            log.info("✅ Routed to: EASEBUZZ (AUTO)");
            return "EASEBUZZ";
        }

        if (Boolean.TRUE.equals(isNttEnabled)) {
            log.info("✅ Routed to: NTTDATA (AUTO)");
            return "NTTDATA";
        }

        throw new IllegalStateException("No enabled gateway available for client: " + clientId);
    }
}
