package com.sabbpe.nttdata.controllers;

import com.sabbpe.nttdata.dtos.SabbPeInitiateRequest;
import com.sabbpe.nttdata.dtos.SabbPeInitiateResponse;
import com.sabbpe.nttdata.dtos.SabbPeRefundRequest;
import com.sabbpe.nttdata.dtos.SabbPeRefundResponse;
import com.sabbpe.nttdata.dtos.SabbPeStatusRequest;
import com.sabbpe.nttdata.dtos.SabbPeStatusResponse;
import com.sabbpe.nttdata.dtos.SabbPeTokenRequest;
import com.sabbpe.nttdata.dtos.SabbPeTokenResponse;
import com.sabbpe.nttdata.services.SabbPeCallbackService;
import com.sabbpe.nttdata.services.SabbPeInitiateService;
import com.sabbpe.nttdata.services.SabbPeRefundService;
import com.sabbpe.nttdata.services.SabbPeStatusService;
import com.sabbpe.nttdata.services.SabbPeTokenService;
import com.sabbpe.nttdata.services.TransactionCallbackService;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/sabbpe/v1")
@RequiredArgsConstructor
public class SabbPeGatewayController {

    private final SabbPeTokenService sabbPeTokenService;
    private final SabbPeInitiateService sabbPeInitiateService;
    private final SabbPeRefundService sabbPeRefundService;
    private final SabbPeStatusService sabbPeStatusService;
    private final SabbPeCallbackService sabbPeCallbackService;
    private final TransactionCallbackService transactionCallbackService;

    @PostMapping("/token")
    public ResponseEntity<SabbPeTokenResponse> generateToken(
            @RequestBody SabbPeTokenRequest request
    ) throws Exception {
        log.info("SABBPE /token request payload:\n{}", LogJsonUtil.toJson(request));

        try {
            SabbPeTokenResponse response = sabbPeTokenService.generateToken(request);
            log.info("SABBPE /token response payload:\n{}", LogJsonUtil.toJson(response));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            log.warn("SABBPE /token validation failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(
                    SabbPeTokenResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (Exception e) {
            log.error("SABBPE /token failed", e);
            return ResponseEntity.internalServerError().body(
                    SabbPeTokenResponse.builder()
                            .status(false)
                            .message("Token generation failed: " + e.getMessage())
                            .build()
            );
        }
    }

    @PostMapping("/initiate")
    public ResponseEntity<SabbPeInitiateResponse> initiatePayment(
            @RequestBody SabbPeInitiateRequest request
    ) throws Exception {
        log.info("SABBPE /initiate request payload:\n{}", LogJsonUtil.toJson(request));

        try {
            SabbPeInitiateResponse response = sabbPeInitiateService.initiatePayment(request);
            log.info("SABBPE /initiate response payload:\n{}", LogJsonUtil.toJson(response));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            log.warn("SABBPE /initiate validation failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(
                    SabbPeInitiateResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (UnsupportedOperationException e) {
            log.warn("SABBPE /initiate unsupported operation: {}", e.getMessage());
            return ResponseEntity.status(503).body(
                    SabbPeInitiateResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (Exception e) {
            log.error("SABBPE /initiate failed", e);
            return ResponseEntity.internalServerError().body(
                    SabbPeInitiateResponse.builder()
                            .status(false)
                            .message("Payment initiation failed: " + e.getMessage())
                            .build()
            );
        }
    }

    @PostMapping("/status")
    public ResponseEntity<SabbPeStatusResponse> getStatus(
            @RequestBody SabbPeStatusRequest request
    ) {
        try {
            SabbPeStatusResponse response = sabbPeStatusService.fetchStatus(request);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            log.warn("SABBPE /status validation failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(
                    SabbPeStatusResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (Exception e) {
            log.error("SABBPE /status failed", e);
            return ResponseEntity.internalServerError().body(
                    SabbPeStatusResponse.builder()
                            .status(false)
                            .message("Status fetch failed: " + e.getMessage())
                            .build()
            );
        }
    }

    @PostMapping("/refund")
    public ResponseEntity<SabbPeRefundResponse> refund(
            @RequestBody SabbPeRefundRequest request
    ) throws Exception {
        log.info("SABBPE /refund request payload:\n{}", LogJsonUtil.toJson(request));

        try {
            SabbPeRefundResponse response = sabbPeRefundService.refund(request);
            log.info("SABBPE /refund response payload:\n{}", LogJsonUtil.toJson(response));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            log.warn("SABBPE /refund validation failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(
                    SabbPeRefundResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (UnsupportedOperationException e) {
            log.warn("SABBPE /refund unsupported operation: {}", e.getMessage());
            return ResponseEntity.status(503).body(
                    SabbPeRefundResponse.builder()
                            .status(false)
                            .message(e.getMessage())
                            .build()
            );
        } catch (Exception e) {
            log.error("SABBPE /refund failed", e);
            return ResponseEntity.internalServerError().body(
                    SabbPeRefundResponse.builder()
                            .status(false)
                            .message("Refund failed: " + e.getMessage())
                            .build()
            );
        }
    }

    @PostMapping(value = "/callback/easebuzz", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public void callbackEasebuzz(
            @RequestParam Map<String, String> payload,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        log.info("SABBPE CALLBACK HIT: method={} uri={} query={} remoteIp={}",
                request.getMethod(),
                request.getRequestURI(),
                request.getQueryString(),
                request.getRemoteAddr());
        log.info("SABBPE /callback/easebuzz payload:\n{}", LogJsonUtil.toJson(payload));

        try {
            String redirectUrl = sabbPeCallbackService.processEasebuzzCallback(payload);
            log.info("SABBPE CALLBACK REDIRECT URL: {}", redirectUrl);
            response.sendRedirect(redirectUrl);
        } catch (Exception e) {
            log.error("SABBPE CALLBACK PROCESSING FAILED", e);
            String fallbackUrl = "https://giftvouchersuat.sabbpe.com/payment-result"
                    + "?status=error"
                    + "&txnid=" + payload.getOrDefault("txnid", "unknown")
                    + "&error=" + URLEncoder.encode("callback_processing_failed", StandardCharsets.UTF_8);
            response.sendRedirect(fallbackUrl);
        }
    }

    @PostMapping("/callback/nttdata")
    public void callbackNttData(
            @RequestParam("encData") String encData,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        log.info("SABBPE NTT CALLBACK HIT: method={} uri={} query={} remoteIp={}",
                request.getMethod(),
                request.getRequestURI(),
                request.getQueryString(),
                request.getRemoteAddr());

        try {
            String redirectUrl = transactionCallbackService.processCallback(encData);
            String normalized = redirectUrl != null && redirectUrl.startsWith("redirect:")
                    ? redirectUrl.substring("redirect:".length())
                    : redirectUrl;
            log.info("SABBPE NTT CALLBACK REDIRECT URL: {}", normalized);
            response.sendRedirect(normalized);
        } catch (Exception e) {
            log.error("SABBPE NTT CALLBACK PROCESSING FAILED", e);
            String fallbackUrl = "https://giftvouchersuat.sabbpe.com/payment-result"
                    + "?status=error"
                    + "&error=" + URLEncoder.encode("callback_processing_failed", StandardCharsets.UTF_8);
            response.sendRedirect(fallbackUrl);
        }
    }
}
