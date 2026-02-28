package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SabbPeCallbackService {

    private final EasebuzzCallbackService easebuzzCallbackService;
    private final MasterTransactionRepository masterTransactionRepository;
    private final ClientProfileService clientProfileService;
    private final RestTemplate restTemplate;
    @Value("${wrapper.callback.strict-signature:false}")
    private boolean strictSignatureValidation;

    /**
     * Process Easebuzz callback via existing callback service, then forward the result
     * to merchant_callback_url configured in client_profile.
     */
    @Transactional
    public String processEasebuzzCallback(Map<String, String> payload) throws Exception {
        log.info("SABBPE CALLBACK SERVICE: incoming payload:\n{}", LogJsonUtil.toJson(payload));

        // 1) Keep existing callback flow untouched (status updates, redirect generation).
        EasebuzzCallbackService.CallbackProcessingResult callbackResult =
                easebuzzCallbackService.processCallbackDetailed(payload);
        String redirectUrl = callbackResult.getRedirectUrl();
        log.info("SABBPE CALLBACK SERVICE: internal redirect URL: {}", redirectUrl);

        if (strictSignatureValidation && !callbackResult.isVerified()) {
            log.warn("SABBPE CALLBACK SERVICE: strict callback verification enabled, forwarding blocked. reason={}",
                    callbackResult.getVerificationReason());
            return redirectUrl;
        }

        // 2) Resolve master transaction by token from callback payload.
        String token = payload.get("udf1");
        if (token == null || token.isBlank()) {
            log.warn("SABBPE CALLBACK SERVICE: udf1 token missing, merchant forwarding skipped");
            return redirectUrl;
        }

        Optional<MasterTransaction> masterOpt = masterTransactionRepository.findByTransactionToken(token);
        if (masterOpt.isEmpty()) {
            log.warn("SABBPE CALLBACK SERVICE: master transaction not found for token, merchant forwarding skipped");
            return redirectUrl;
        }

        MasterTransaction masterTxn = masterOpt.get();
        log.info("SABBPE CALLBACK SERVICE: resolved master transaction id={}", masterTxn.getId());

        // Avoid duplicate forwarding.
        if (masterTxn.isCallbackForwarded()) {
            log.info("SABBPE CALLBACK SERVICE: callback already forwarded for id={}, skipping", masterTxn.getId());
            return redirectUrl;
        }

        // 3) Load merchant callback URL.
        Optional<Map<String, Object>> merchantConfig = clientProfileService.getSabbPeMerchantConfig(
                masterTxn.getTransactionUserId(),
                masterTxn.getTransactionMerchantId()
        );

        if (merchantConfig.isEmpty()) {
            log.warn("SABBPE CALLBACK SERVICE: merchant config missing, forwarding skipped for id={}", masterTxn.getId());
            return redirectUrl;
        }

        String merchantCallbackUrl = String.valueOf(merchantConfig.get().get("merchantCallbackUrl"));
        if (merchantCallbackUrl == null || merchantCallbackUrl.isBlank() || "null".equalsIgnoreCase(merchantCallbackUrl)) {
            log.warn("SABBPE CALLBACK SERVICE: merchant_callback_url not configured, forwarding skipped for id={}", masterTxn.getId());
            return redirectUrl;
        }

        // 4) Build forwarding payload.
        Map<String, Object> forwardPayload = new HashMap<>();
        forwardPayload.put("source", "SABBPE");
        forwardPayload.put("gateway", "EASEBUZZ");
        forwardPayload.put("master_transaction_id", masterTxn.getId());
        forwardPayload.put("merchant_order_ref", masterTxn.getMerchantOrderRef());
        forwardPayload.put("selected_gateway", masterTxn.getSelectedGateway());
        forwardPayload.put("status", masterTxn.getStatus() != null ? masterTxn.getStatus().name() : null);
        forwardPayload.put("callback_payload", payload);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(forwardPayload, headers);

        log.info("SABBPE CALLBACK SERVICE: forwarding callback to merchant URL={} payload:\n{}",
                merchantCallbackUrl, LogJsonUtil.toJson(forwardPayload));

        try {
            ResponseEntity<String> forwardResponse = restTemplate.exchange(
                    merchantCallbackUrl,
                    HttpMethod.POST,
                    entity,
                    String.class
            );

            log.info("SABBPE CALLBACK SERVICE: merchant callback response status={} body={}",
                    forwardResponse.getStatusCode(), forwardResponse.getBody());

            if (forwardResponse.getStatusCode().is2xxSuccessful()) {
                masterTxn.setCallbackForwarded(true);
                masterTransactionRepository.save(masterTxn);
                log.info("SABBPE CALLBACK SERVICE: callback_forwarded=true saved for id={}", masterTxn.getId());
            } else {
                log.warn("SABBPE CALLBACK SERVICE: merchant callback non-2xx for id={}, not marking forwarded",
                        masterTxn.getId());
            }
        } catch (RestClientException e) {
            log.error("SABBPE CALLBACK SERVICE: merchant callback forward failed for id={}, keeping redirect flow intact",
                    masterTxn.getId(), e);
        }

        return redirectUrl;
    }
}
