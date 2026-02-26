package com.sabbpe.nttdata.controllers;

import com.sabbpe.nttdata.dtos.UpiDeeplinkPortalRequest;
import com.sabbpe.nttdata.dtos.UpiDeeplinkSendRequest;
import com.sabbpe.nttdata.services.UpiDeeplinkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * UPI Deeplink Controller (Stub - Phase-1 not supported).
 * 
 * Returns HTTP 503 Service Unavailable for all UPI operations.
 * Phase-2 will implement actual UPI deeplink functionality.
 */
@Slf4j
@RestController
@RequestMapping("/sabbpe/v1/upi")
@RequiredArgsConstructor
public class UpiDeeplinkController {

    private final UpiDeeplinkService upiDeeplinkService;

    @PostMapping("/deeplink/portal")
    public ResponseEntity<Map<String, Object>> initiatePortal(
            @RequestBody UpiDeeplinkPortalRequest request
    ) throws Exception {
        log.warn("⚠️  UPI Portal initiation requested (Phase-1 not supported)");

        Map<String, Object> response = upiDeeplinkService.initiateUpiDeeplink(request);

        return ResponseEntity.status(503).body(response);
    }

    @PostMapping("/deeplink/send")
    public ResponseEntity<Map<String, Object>> sendDeeplink(
            @RequestBody UpiDeeplinkSendRequest request
    ) throws Exception {
        log.warn("⚠️  UPI Deeplink send requested (Phase-1 not supported)");

        Map<String, Object> response = upiDeeplinkService.sendUpiDeeplink(request);

        return ResponseEntity.status(503).body(response);
    }
}
