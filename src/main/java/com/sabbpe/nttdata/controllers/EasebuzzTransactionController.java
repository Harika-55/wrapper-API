package com.sabbpe.nttdata.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sabbpe.nttdata.dtos.EasebuzzInitiateRequest;
import com.sabbpe.nttdata.services.EasebuzzCallbackService;
import com.sabbpe.nttdata.services.EasebuzzTransactionService;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/easebuzz")
@RequiredArgsConstructor
public class EasebuzzTransactionController {

    private final EasebuzzTransactionService easebuzzTransactionService;
    private final EasebuzzCallbackService easebuzzCallbackService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String DEFAULT_FRONTEND_URL = "https://giftvouchersuat.sabbpe.com";

    @PostMapping("/initiate")
    public ResponseEntity<Map<String, Object>> initiatePayment(
            @RequestBody EasebuzzInitiateRequest request) throws Exception {

        log.info("EASEBUZZ /initiate request payload:\n{}", LogJsonUtil.toJson(request));
        Map<String, Object> response = easebuzzTransactionService.initiatePayment(request);
        log.info("EASEBUZZ /initiate response payload:\n{}", LogJsonUtil.toJson(response));
        return ResponseEntity.ok(response);
    }

    @PostMapping(value = "/callback", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public void handleCallbackForm(
            @RequestParam Map<String, String> payload,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        processCallback(payload, request, response, "FORM");
    }

    @PostMapping(value = "/callback", consumes = MediaType.APPLICATION_JSON_VALUE)
    public void handleCallbackJson(
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        processCallback(normalizeMap(payload), request, response, "JSON");
    }

    @PostMapping(value = "/callback", consumes = MediaType.ALL_VALUE)
    public void handleCallbackAny(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        Map<String, String> payload = extractPayloadFallback(request, rawBody);
        processCallback(payload, request, response, "FALLBACK");
    }

    private Map<String, String> extractPayloadFallback(HttpServletRequest request, String rawBody) {
        Map<String, String> payload = new LinkedHashMap<>();

        request.getParameterMap().forEach((k, v) -> {
            if (v != null && v.length > 0) {
                payload.put(k, v[0]);
            }
        });

        if (!payload.isEmpty()) {
            return payload;
        }

        if (rawBody == null || rawBody.isBlank()) {
            return payload;
        }

        String contentType = request.getContentType() == null ? "" : request.getContentType().toLowerCase();

        try {
            if (contentType.contains(MediaType.APPLICATION_JSON_VALUE)) {
                Map<String, Object> map = objectMapper.readValue(rawBody, Map.class);
                return normalizeMap(map);
            }

            // Try key=value&key2=value2 parsing for unknown/x-www-form-urlencoded-like bodies.
            for (String pair : rawBody.split("&")) {
                if (pair == null || pair.isBlank()) {
                    continue;
                }
                int idx = pair.indexOf('=');
                String rawKey = idx >= 0 ? pair.substring(0, idx) : pair;
                String rawVal = idx >= 0 ? pair.substring(idx + 1) : "";
                String key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8);
                String val = URLDecoder.decode(rawVal, StandardCharsets.UTF_8);
                payload.put(key, val);
            }
        } catch (Exception ex) {
            log.warn("EASEBUZZ CALLBACK FALLBACK PARSE FAILED: contentType={} rawBody={}", contentType, rawBody);
        }

        return payload;
    }

    private Map<String, String> normalizeMap(Map<String, Object> payload) {
        Map<String, String> normalizedPayload = new LinkedHashMap<>();
        if (payload != null) {
            payload.forEach((k, v) -> normalizedPayload.put(k, v == null ? "" : String.valueOf(v)));
        }
        return normalizedPayload;
    }

    private void processCallback(
            Map<String, String> payload,
            HttpServletRequest request,
            HttpServletResponse response,
            String sourceType
    ) throws IOException {
        try {
            log.info("EASEBUZZ CALLBACK HIT: sourceType={} method={} uri={} query={} remoteIp={}",
                    sourceType,
                    request.getMethod(),
                    request.getRequestURI(),
                    request.getQueryString(),
                    request.getRemoteAddr());
            log.info("EASEBUZZ CALLBACK HEADERS: contentType={} host={} x-forwarded-for={} user-agent={}",
                    request.getContentType(),
                    request.getHeader("Host"),
                    request.getHeader("X-Forwarded-For"),
                    request.getHeader("User-Agent"));
            log.info("EASEBUZZ CALLBACK {} PAYLOAD:\n{}", sourceType, LogJsonUtil.toJson(payload));

            String redirectUrl = easebuzzCallbackService.processCallback(payload);

            log.info("EASEBUZZ CALLBACK REDIRECT URL: {}", redirectUrl);
            response.sendRedirect(redirectUrl);

        } catch (Exception e) {
            log.error("EASEBUZZ CALLBACK PROCESSING FAILED: {}", e.getMessage(), e);

            try {
                String frontendUrl = payload.get("udf2");
                if (frontendUrl == null || frontendUrl.isBlank()) {
                    frontendUrl = DEFAULT_FRONTEND_URL;
                }
                if (frontendUrl.endsWith("/")) {
                    frontendUrl = frontendUrl.substring(0, frontendUrl.length() - 1);
                }

                String errorUrl = frontendUrl + "/payment-result"
                        + "?status=error"
                        + "&txnid=" + payload.getOrDefault("txnid", "unknown")
                        + "&error=" + URLEncoder.encode(
                        "System error: " + e.getMessage(),
                        StandardCharsets.UTF_8);

                response.sendRedirect(errorUrl);
                log.info("EASEBUZZ CALLBACK FALLBACK REDIRECT URL: {}", errorUrl);

            } catch (Exception fallbackError) {
                log.error("EASEBUZZ CALLBACK FALLBACK REDIRECT FAILED: {}", fallbackError.getMessage());
            }
        }
    }
}
