package com.sabbpe.nttdata.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.sabbpe.nttdata.enums.TransactionStatus;
import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.models.NttTransaction;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.repositories.NttTransactionRepository;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import com.sabbpe.nttdata.utils.NttCrypto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
public class TransactionCallbackService {

    private final NttCrypto nttCrypto;
    private final MasterTransactionRepository masterTransactionRepository;
    private final NttTransactionRepository nttTransactionRepository;
    private final ClientProfileService clientProfileService;
    private final RestTemplate restTemplate;
    @Value("${wrapper.callback.strict-signature:false}")
    private boolean strictSignatureValidation;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public String processCallback(String encData) {
        String frontendUrl = null;
        String merchTxnId = null;
        String encryptedData = null;

        try {
            // Step 1: Decrypt callback data
            String decryptedJson = nttCrypto.decryptResponse(encData);
            log.info(" Callback received and decrypted");

            // Step 2: Parse callback JSON
            JsonNode root = objectMapper.readTree(decryptedJson);

            // Step 3: Extract critical fields
            String transactionToken = extractField(root, "udf6");
            frontendUrl = extractField(root, "udf7");
            encryptedData = extractField(root, "udf10");
            merchTxnId = root.path("payInstrument")
                    .path("merchDetails")
                    .path("merchTxnId")
                    .asText();
            String statusCode = extractStatusCode(root);
            Long atomTxnId = extractAtomTxnId(root);
            BigDecimal totalAmount = extractTotalAmount(root);
            validateRequiredFields(transactionToken, merchTxnId, statusCode);
            verifyCallbackSignature(root);

            log.info(" Processing callback | MerchTxnId: {} | Status: {}",
                    merchTxnId, statusCode);

            // Step 4: Find master transaction
            MasterTransaction masterTxn = masterTransactionRepository
                    .findByTransactionToken(transactionToken)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Transaction not found for token: " + transactionToken
                    ));

            //  Step 5: Check idempotency
            if (isCallbackAlreadyProcessed(masterTxn) && masterTxn.isCallbackForwarded()) {
                log.warn(" Duplicate callback detected for txn: {}", masterTxn.getId());
                return buildRedirectUrl(frontendUrl, encryptedData, null);
            }

            // Step 6: Save/Update NttTransaction (JSON ONLY)
            saveOrUpdateNttTransaction(
                    masterTxn.getId(),
                    decryptedJson,
                    atomTxnId,
                    merchTxnId,
                    statusCode,
                    totalAmount
            );

            //Step 7: Update master transaction status (skip if already terminal)
            if (!isCallbackAlreadyProcessed(masterTxn)) {
                updateMasterTransaction(masterTxn, statusCode, atomTxnId, totalAmount);
            } else {
                log.info("Master transaction already terminal status={}, skipping status update", masterTxn.getStatus());
            }

            // Step 8: Forward callback to merchant callback URL and set callback_forwarded
            forwardCallbackToMerchant(masterTxn, root, statusCode, merchTxnId);

            log.info("Callback processed successfully for merchTxnId: {}", merchTxnId);

            // Step 9: Redirect to frontend
            return buildRedirectUrl(frontendUrl, encryptedData, null);

        } catch (IllegalArgumentException e) {
            log.error("Validation error: {}", e.getMessage());
            return buildRedirectUrl(frontendUrl, encryptedData, "invalid_transaction");

        } catch (SecurityException e) {
            log.error("Signature validation failed: {}", e.getMessage());
            return buildRedirectUrl(frontendUrl, encryptedData, "invalid_signature");

        } catch (Exception e) {
            log.error("❌ Callback processing failed", e);
            return buildRedirectUrl(frontendUrl, encryptedData, "callback_failed");
        }
    }

    private void forwardCallbackToMerchant(
            MasterTransaction masterTxn,
            JsonNode callbackRoot,
            String statusCode,
            String merchTxnId
    ) {
        if (masterTxn.isCallbackForwarded()) {
            log.info("Callback already forwarded for masterTxnId={}, skipping merchant forward", masterTxn.getId());
            return;
        }

        Optional<Map<String, Object>> merchantConfig = clientProfileService.getSabbPeMerchantConfig(
                masterTxn.getTransactionUserId(),
                masterTxn.getTransactionMerchantId()
        );

        if (merchantConfig.isEmpty()) {
            log.warn("Merchant config not found for forward; masterTxnId={}", masterTxn.getId());
            return;
        }

        String merchantCallbackUrl = String.valueOf(merchantConfig.get().get("merchantCallbackUrl"));
        if (merchantCallbackUrl == null || merchantCallbackUrl.isBlank() || "null".equalsIgnoreCase(merchantCallbackUrl)) {
            log.warn("merchant_callback_url missing; skipping forward for masterTxnId={}", masterTxn.getId());
            return;
        }

        Map<String, Object> forwardPayload = new HashMap<>();
        forwardPayload.put("source", "SABBPE");
        forwardPayload.put("gateway", "NTTDATA");
        forwardPayload.put("master_transaction_id", masterTxn.getId());
        forwardPayload.put("merchant_order_ref", masterTxn.getMerchantOrderRef());
        forwardPayload.put("selected_gateway", masterTxn.getSelectedGateway());
        forwardPayload.put("status", masterTxn.getStatus() != null ? masterTxn.getStatus().name() : null);
        forwardPayload.put("gateway_status_code", statusCode);
        forwardPayload.put("txnid", merchTxnId);
        forwardPayload.put("callback_payload", objectMapper.convertValue(
                callbackRoot,
                new TypeReference<Map<String, Object>>() {}
        ));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(forwardPayload, headers);

        try {
            log.info("Forwarding NTT callback to merchant URL={} payload={}",
                    merchantCallbackUrl, LogJsonUtil.toJson(forwardPayload));
            ResponseEntity<String> forwardResponse = restTemplate.exchange(
                    merchantCallbackUrl,
                    HttpMethod.POST,
                    entity,
                    String.class
            );
            log.info("Merchant callback response status={} body={}", forwardResponse.getStatusCode(), forwardResponse.getBody());

            if (forwardResponse.getStatusCode().is2xxSuccessful()) {
                masterTxn.setCallbackForwarded(true);
                masterTransactionRepository.save(masterTxn);
                log.info("callback_forwarded=true saved for masterTxnId={}", masterTxn.getId());
            } else {
                log.warn("merchant callback non-2xx for masterTxnId={}, keeping callback_forwarded=false", masterTxn.getId());
            }
        } catch (Exception e) {
            log.error("merchant callback forward failed for masterTxnId={}", masterTxn.getId(), e);
        }
    }

    /**
     * Check if callback already processed
     */
    private boolean isCallbackAlreadyProcessed(MasterTransaction masterTxn) {
        return masterTxn.getStatus() == TransactionStatus.SUCCESS ||
                masterTxn.getStatus() == TransactionStatus.FAILED;
    }

    /**
     * Save NttTransaction - ONLY JSON + minimal fields
     */
    private void saveOrUpdateNttTransaction(
            String masterTransactionId,
            String callbackJson,
            Long atomTxnId,
            String merchTxnId,
            String statusCode,
            BigDecimal totalAmount) {

        Optional<NttTransaction> existingOpt =
                nttTransactionRepository.findByMasterTransactionId(masterTransactionId);

        NttTransaction nttTxn = existingOpt.orElse(
                NttTransaction.builder().build()
        );

        // Set ONLY essential fields
        nttTxn.setMasterTransactionId(masterTransactionId);
        nttTxn.setMerchTxnId(merchTxnId);
        nttTxn.setAtomTxnId(atomTxnId);
        nttTxn.setGatewayStatusCode(statusCode);
        nttTxn.setTotalAmount(totalAmount);

        // Store ONLY the callback JSON
        nttTxn.setResponsePayload(callbackJson);

        nttTransactionRepository.save(nttTxn);
        log.info(" NttTransaction saved with callback JSON");
    }

    /**
     * Update master transaction status
     */
    private void updateMasterTransaction(
            MasterTransaction masterTxn,
            String statusCode,
            Long atomTxnId,
            BigDecimal totalAmount) {

        // Map gateway status to enum
        if ("OTS0000".equalsIgnoreCase(statusCode)) {
            masterTxn.setStatus(TransactionStatus.SUCCESS);
        } else if ("OTS0001".equalsIgnoreCase(statusCode)) {
            masterTxn.setStatus(TransactionStatus.FAILED);
        } else {
            masterTxn.setStatus(TransactionStatus.PENDING);
        }

        // Update final amount
        if (totalAmount != null) {
            masterTxn.setAmountFinal(totalAmount);
        }

        // Timestamp handled by @UpdateTimestamp on completedAt
        masterTransactionRepository.save(masterTxn);
        log.info(" Master transaction updated: {}", masterTxn.getStatus());
    }

    /**
     * Build redirect URL
     */
    private String buildRedirectUrl(String frontendUrl, String merchTxnId, String error) {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            frontendUrl = "https://giftvouchersuat.sabbpe.com/payment-result";
        }

        try {
            StringBuilder url = new StringBuilder("redirect:").append(frontendUrl);

            if (merchTxnId != null) {
                url.append("?txnId=")
                        .append(URLEncoder.encode(merchTxnId, StandardCharsets.UTF_8));
            }

            if (error != null) {
                url.append(merchTxnId != null ? "&" : "?")
                        .append("error=").append(error);
            }

            return url.toString();
        } catch (Exception e) {
            log.error("Error building redirect URL", e);
            return "redirect:" + frontendUrl;
        }
    }

    /**
     * Extract field from extras
     */
    private String extractField(JsonNode root, String udfField) {
        JsonNode node = root.path("payInstrument")
                .path("extras")
                .path(udfField);
        return node.isMissingNode() ? null : node.asText();
    }

    /**
     * Extract status code
     */
    private String extractStatusCode(JsonNode root) {
        return root.path("payInstrument")
                .path("responseDetails")
                .path("statusCode")
                .asText();
    }

    /**
     * Extract atom transaction ID
     */
    private Long extractAtomTxnId(JsonNode root) {
        JsonNode node = root.path("payInstrument")
                .path("payDetails")
                .path("atomTxnId");
        return node.isNumber() ? node.asLong() : null;
    }

    /**
     * Extract total amount
     */
    private BigDecimal extractTotalAmount(JsonNode root) {
        JsonNode node = root.path("payInstrument")
                .path("payDetails")
                .path("totalAmount");
        return node.isNumber() ? BigDecimal.valueOf(node.asDouble()) : null;
    }

    private void validateRequiredFields(String transactionToken, String merchTxnId, String statusCode) {
        if (transactionToken == null || transactionToken.isBlank()) {
            throw new IllegalArgumentException("Missing callback token (udf6)");
        }
        if (merchTxnId == null || merchTxnId.isBlank()) {
            throw new IllegalArgumentException("Missing merchTxnId in callback");
        }
        if (statusCode == null || statusCode.isBlank()) {
            throw new IllegalArgumentException("Missing statusCode in callback");
        }
    }

    private void verifyCallbackSignature(JsonNode root) {
        String signature = root.path("payInstrument").path("payDetails").path("signature").asText(null);
        if (signature == null || signature.isBlank()) {
            if (strictSignatureValidation) {
                throw new SecurityException("NTT callback signature missing");
            }
            log.warn("NTT callback signature not present; skipping signature validation");
            return;
        }

        String merchId = root.path("payInstrument").path("merchDetails").path("merchId").asText(null);
        String atomTxnId = root.path("payInstrument").path("payDetails").path("atomTxnId").asText(null);
        String merchTxnId = root.path("payInstrument").path("merchDetails").path("merchTxnId").asText(null);
        JsonNode totalAmountNode = root.path("payInstrument").path("payDetails").path("totalAmount");
        String txnStatusCode = root.path("payInstrument").path("responseDetails").path("statusCode").asText(null);
        JsonNode subChannelNode = root.path("payInstrument").path("payModeSpecificData").path("subChannel");
        String subChannel = null;
        if (subChannelNode.isArray() && subChannelNode.size() > 0) {
            subChannel = subChannelNode.get(0).asText(null);
        } else if (subChannelNode.isTextual()) {
            subChannel = subChannelNode.asText(null);
        }
        String bankTxnId = root.path("payInstrument").path("payModeSpecificData").path("bankDetails")
                .path("bankTxnId").asText(null);

        if (merchId == null || atomTxnId == null || merchTxnId == null || txnStatusCode == null
                || subChannel == null || bankTxnId == null || !totalAmountNode.isNumber()) {
            if (strictSignatureValidation) {
                throw new SecurityException("NTT callback signature validation fields missing");
            }
            log.warn("NTT callback signature validation skipped due to incomplete fields");
            return;
        }

        // As per NDPS Transaction API (Non-seamless): signature raw string
        // merchId + atomTxnId + merchTxnId + totalAmount + txnStatusCode + subChannel + bankTxnId
        String totalAmount = String.format("%.2f", totalAmountNode.asDouble());
        String raw = merchId + atomTxnId + merchTxnId + totalAmount + txnStatusCode + subChannel + bankTxnId;
        String calculated = nttCrypto.generateResponseSignature(raw);
        if (!calculated.equalsIgnoreCase(signature)) {
            if (strictSignatureValidation) {
                throw new SecurityException("NTT callback signature mismatch");
            }
            log.warn("NTT callback signature mismatch; strict mode disabled, continuing");
        }
    }
}
