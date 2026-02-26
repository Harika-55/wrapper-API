package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.dtos.UpiDeeplinkPortalRequest;
import com.sabbpe.nttdata.dtos.UpiDeeplinkSendRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * UPI Deeplink Service (Stub - Phase-1 not supported).
 * 
 * Returns HTTP 503 Service Unavailable for all UPI operations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpiDeeplinkService {

    /**
     * Stub: Initiate UPI deeplink.
     * Phase-1: Not supported.
     */
    public Map<String, Object> initiateUpiDeeplink(UpiDeeplinkPortalRequest request) throws Exception {
        log.warn("⚠️  UPI Deeplink requested but not supported in Phase-1");
        
        Map<String, Object> response = new HashMap<>();
        response.put("status", false);
        response.put("message", "UPI Deeplink service not available in Phase-1. Coming soon.");
        response.put("error_code", "SERVICE_UNAVAILABLE");
        
        return response;
    }

    /**
     * Stub: Send UPI deeplink.
     * Phase-1: Not supported.
     */
    public Map<String, Object> sendUpiDeeplink(UpiDeeplinkSendRequest request) throws Exception {
        log.warn("⚠️  UPI Send Deeplink requested but not supported in Phase-1");
        
        Map<String, Object> response = new HashMap<>();
        response.put("status", false);
        response.put("message", "UPI Deeplink send service not available in Phase-1. Coming soon.");
        response.put("error_code", "SERVICE_UNAVAILABLE");
        
        return response;
    }
}
