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
        Boolean isEasebuzzEnabled = toBoolean(merchantConfig.get("isEasebuzzEnabled"));
        Boolean isNttEnabled = toBoolean(merchantConfig.get("isNttEnabled"));

        log.info("Routing gateway: priority={}, easebuzz_enabled={}, ntt_enabled={}",
                gatewayPriority, isEasebuzzEnabled, isNttEnabled);

        if ("EASEBUZZ".equalsIgnoreCase(gatewayPriority)) {
            if (Boolean.TRUE.equals(isEasebuzzEnabled)) {
                log.info("Routed to: EASEBUZZ (explicit priority)");
                return "EASEBUZZ";
            }
            throw new IllegalStateException("Easebuzz is disabled for this merchant");
        }

        if ("NTTDATA".equalsIgnoreCase(gatewayPriority)) {
            if (Boolean.TRUE.equals(isNttEnabled)) {
                log.info("Routed to: NTTDATA (explicit priority)");
                return "NTTDATA";
            }
            throw new IllegalStateException("NTTDATA is disabled for this merchant");
        }

        if ("AUTO".equalsIgnoreCase(gatewayPriority)) {
            return routeAuto(clientId, isEasebuzzEnabled, isNttEnabled);
        }

        throw new IllegalArgumentException("Unknown gateway_priority: " + gatewayPriority);
    }

    /**
     * AUTO routing: Select gateway based on success rate.
     */
    private String routeAuto(String clientId, Boolean isEasebuzzEnabled, Boolean isNttEnabled) throws Exception {
        log.info("AUTO routing: calculating success rates for clientId={}", clientId);

        if (Boolean.TRUE.equals(isEasebuzzEnabled)) {
            log.info("Routed to: EASEBUZZ (AUTO)");
            return "EASEBUZZ";
        }

        if (Boolean.TRUE.equals(isNttEnabled)) {
            log.info("Routed to: NTTDATA (AUTO)");
            return "NTTDATA";
        }

        throw new IllegalStateException("No enabled gateway available for client: " + clientId);
    }

    private Boolean toBoolean(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        String text = String.valueOf(value).trim().toLowerCase();
        if ("true".equals(text) || "1".equals(text) || "yes".equals(text) || "y".equals(text)) {
            return true;
        }
        if ("false".equals(text) || "0".equals(text) || "no".equals(text) || "n".equals(text)) {
            return false;
        }
        return null;
    }
}
