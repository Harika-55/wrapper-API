package com.sabbpe.nttdata.services;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sabbpe.nttdata.dtos.RefundRequest;
import com.sabbpe.nttdata.dtos.SabbPeRefundRequest;
import com.sabbpe.nttdata.dtos.SabbPeRefundResponse;
import com.sabbpe.nttdata.enums.TransactionStatus;
import com.sabbpe.nttdata.models.EasebuzzTransaction;
import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.models.NttTransaction;
import com.sabbpe.nttdata.repositories.EasebuzzTransactionRepository;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.repositories.NttTransactionRepository;
import com.sabbpe.nttdata.utils.HashUtil;
import com.sabbpe.nttdata.utils.LogJsonUtil;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SabbPeRefundService {

    private final ClientProfileService clientProfileService;
    private final MasterTransactionRepository masterTransactionRepository;
    private final NttTransactionRepository nttTransactionRepository;
    private final EasebuzzTransactionRepository easebuzzTransactionRepository;
    private final RefundService refundService;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${easebuzz.url.refund.v2}")
    private String easebuzzRefundV2Url;

    @Transactional
    public SabbPeRefundResponse refund(SabbPeRefundRequest request) throws Exception {
        log.info("SABBPE /refund request payload:\n{}", LogJsonUtil.toJson(request));
        validateRequest(request);

        Map<String, Object> merchant = clientProfileService
                .getSabbPeMerchantConfig(request.getSabbpeUserId(), request.getSabbpeMerchantId())
                .orElseThrow(() -> new IllegalArgumentException("Invalid merchant credentials"));

        String dbPassword = String.valueOf(merchant.get("transactionPassword"));
        if (!request.getSabbpePassword().equals(dbPassword)) {
            throw new IllegalArgumentException("Invalid merchant credentials");
        }

        String clientId = String.valueOf(merchant.get("clientId"));
        MasterTransaction masterTxn = resolveMasterTransaction(request, clientId);
        if (!request.getSabbpeUserId().equals(masterTxn.getTransactionUserId())
                || !request.getSabbpeMerchantId().equals(masterTxn.getTransactionMerchantId())) {
            throw new IllegalArgumentException("Transaction does not belong to this merchant");
        }

        String gateway = firstNonBlank(masterTxn.getSelectedGateway(), masterTxn.getProcessor(), "UNKNOWN");
        if ("NTTDATA".equalsIgnoreCase(gateway)) {
            return refundNtt(masterTxn, request);
        }
        if ("EASEBUZZ".equalsIgnoreCase(gateway)) {
            return refundEasebuzz(masterTxn, request);
        }
        throw new UnsupportedOperationException("Refund not supported for gateway: " + gateway);
    }

    private SabbPeRefundResponse refundNtt(MasterTransaction masterTxn, SabbPeRefundRequest request) throws Exception {
        NttTransaction nttTxn = nttTransactionRepository.findByMasterTransactionId(masterTxn.getId())
                .orElseThrow(() -> new IllegalArgumentException("NTT transaction details not found"));

        Map<String, Object> nttMapping = clientProfileService.getNttMappingByCustomer(
                nttTxn.getCustomerEmail(),
                nttTxn.getCustomerMobile()
        );
        if (nttMapping == null || nttMapping.isEmpty()) {
            throw new IllegalStateException("NTT merchant mapping not found");
        }

        RefundRequest refundRequest = new RefundRequest();
        RefundRequest.PayInstrument instrument = new RefundRequest.PayInstrument();

        RefundRequest.HeadDetails head = new RefundRequest.HeadDetails();
        head.setApi("REFUNDINIT");
        head.setSource("OTS");
        instrument.setHeadDetails(head);

        RefundRequest.MerchDetails merch = new RefundRequest.MerchDetails();
        merch.setMerchId(Integer.parseInt(String.valueOf(nttMapping.get("nttMerchantId"))));
        merch.setPassword(String.valueOf(nttMapping.get("nttPassword")));
        merch.setMerchTxnId(firstNonBlank(nttTxn.getMerchTxnId(), masterTxn.getMerchantOrderRef()));
        instrument.setMerchDetails(merch);

        RefundRequest.PayDetails pay = new RefundRequest.PayDetails();
        pay.setAtomTxnId(nttTxn.getAtomTxnId());
        pay.setTotalRefundAmount(request.getRefundAmount());
        pay.setTxnCurrency(firstNonBlank(nttTxn.getCurrency(), "INR"));

        RefundRequest.ProdDetails prod = new RefundRequest.ProdDetails();
        prod.setProdName("NSE");
        prod.setProdRefundAmount(request.getRefundAmount());
        prod.setProdRefundId("RF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        pay.setProdDetails(List.of(prod));
        instrument.setPayDetails(pay);

        refundRequest.setPayInstrument(instrument);
        String gatewayResponse = refundService.refund(refundRequest);

        boolean success = isNttRefundSuccess(gatewayResponse);
        if (success) {
            masterTxn.setStatus(TransactionStatus.REFUNDED);
            masterTransactionRepository.save(masterTxn);
        }

        return SabbPeRefundResponse.builder()
                .status(success)
                .message(success ? "Refund initiated successfully" : "Refund request processed with non-success status")
                .gateway("NTTDATA")
                .transactionId(masterTxn.getId())
                .merchantOrderRef(masterTxn.getMerchantOrderRef())
                .txnid(firstNonBlank(nttTxn.getMerchTxnId(), masterTxn.getMerchantOrderRef()))
                .refundStatus(success ? "REFUNDED" : "PENDING")
                .gatewayStatusCode(success ? "SUCCESS" : "NON_SUCCESS")
                .gatewayResponse(gatewayResponse)
                .build();
    }

    private SabbPeRefundResponse refundEasebuzz(MasterTransaction masterTxn, SabbPeRefundRequest request) throws Exception {
        EasebuzzTransaction easebuzzTxn = easebuzzTransactionRepository.findByMasterTransactionId(masterTxn.getId())
                .orElseThrow(() -> new IllegalArgumentException("Easebuzz transaction details not found"));

        Map<String, Object> mapping = clientProfileService.getEasebuzzMappingByClientId(masterTxn.getClientId());
        if (mapping == null || mapping.isEmpty()) {
            throw new IllegalStateException("Easebuzz credentials not configured");
        }

        String key = String.valueOf(mapping.get("easebuzzKey"));
        String salt = String.valueOf(mapping.get("easebuzzSalt"));
        String txnid = firstNonBlank(easebuzzTxn.getTxnid(), masterTxn.getMerchantOrderRef());
        String easebuzzId = resolveEasebuzzId(easebuzzTxn);
        if (easebuzzId == null) {
            throw new IllegalArgumentException("Easepay ID missing for this transaction. Refund can run only after callback stores easepay_id.");
        }

        String merchantRefundId = "RF-" + masterTxn.getMerchantOrderRef() + "-" + System.currentTimeMillis();
        String amount = request.getRefundAmount().toString();

        String hashPlain = String.join("|",
                key,
                txnid,
                amount,
                amount,
                easebuzzId,
                merchantRefundId,
                salt
        );
        String hash = HashUtil.sha512Hex(hashPlain);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        body.add("key", key);
        body.add("txnid", txnid);
        body.add("amount", amount);
        body.add("refund_amount", amount);
        body.add("easebuzz_id", easebuzzId);
        body.add("merchant_refund_id", merchantRefundId);
        body.add("email", firstNonBlank(easebuzzTxn.getCustomerEmail(), ""));
        body.add("phone", firstNonBlank(easebuzzTxn.getCustomerPhone(), ""));
        body.add("description", firstNonBlank(request.getReason(), "SabbPe wrapper refund"));
        body.add("hash", hash);

        ResponseEntity<String> response = restTemplate.exchange(
                easebuzzRefundV2Url,
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                String.class
        );
        String gatewayResponse = response.getBody();
        boolean success = isEasebuzzRefundSuccess(gatewayResponse);
        if (success) {
            masterTxn.setStatus(TransactionStatus.REFUNDED);
            masterTransactionRepository.save(masterTxn);
        }

        return SabbPeRefundResponse.builder()
                .status(success)
                .message(success ? "Refund initiated successfully" : "Refund request processed with non-success status")
                .gateway("EASEBUZZ")
                .transactionId(masterTxn.getId())
                .merchantOrderRef(masterTxn.getMerchantOrderRef())
                .txnid(txnid)
                .refundStatus(success ? "REFUNDED" : "PENDING")
                .gatewayStatusCode(success ? "SUCCESS" : "NON_SUCCESS")
                .gatewayResponse(gatewayResponse)
                .build();
    }

    private MasterTransaction resolveMasterTransaction(SabbPeRefundRequest request, String clientId) {
        if (request.getTransactionId() != null && !request.getTransactionId().isBlank()) {
            MasterTransaction txn = masterTransactionRepository.findById(request.getTransactionId())
                    .orElseThrow(() -> new IllegalArgumentException("Transaction not found"));
            if (!clientId.equals(txn.getClientId())) {
                throw new IllegalArgumentException("Transaction does not belong to this merchant");
            }
            return txn;
        }

        return masterTransactionRepository
                .findTopByClientIdAndMerchantOrderRefOrderByInitiatedAtDesc(clientId, request.getMerchantOrderRef())
                .orElseThrow(() -> new IllegalArgumentException("Transaction not found"));
    }

    private void validateRequest(SabbPeRefundRequest request) {
        if (request.getSabbpeUserId() == null || request.getSabbpeUserId().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_userid");
        }
        if (request.getSabbpeMerchantId() == null || request.getSabbpeMerchantId().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_merchantid");
        }
        if (request.getSabbpePassword() == null || request.getSabbpePassword().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_password");
        }
        if ((request.getTransactionId() == null || request.getTransactionId().isBlank())
                && (request.getMerchantOrderRef() == null || request.getMerchantOrderRef().isBlank())) {
            throw new IllegalArgumentException("Provide transaction_id or merchant_order_ref");
        }
        if (request.getRefundAmount() == null || request.getRefundAmount() <= 0) {
            throw new IllegalArgumentException("Invalid refund_amount");
        }
    }

    private boolean isNttRefundSuccess(String rawResponse) {
        return rawResponse != null
                && rawResponse.toUpperCase().contains("SUCCESS")
                && rawResponse.contains("OTS0000");
    }

    private boolean isEasebuzzRefundSuccess(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            return false;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(rawResponse, new TypeReference<>() {});
            Object statusObj = parsed.get("status");
            return "1".equals(String.valueOf(statusObj)) || "success".equalsIgnoreCase(String.valueOf(statusObj));
        } catch (Exception e) {
            return rawResponse.toLowerCase().contains("success");
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String resolveEasebuzzId(EasebuzzTransaction txn) {
        String direct = firstNonBlank(txn.getEasepayId());
        if (direct != null) {
            return direct;
        }

        // Fallback: try extracting from stored callback payload variants.
        String fromResponse = extractEasepayIdFromJson(txn.getResponsePayload());
        if (fromResponse != null) {
            return fromResponse;
        }

        String fromRequest = extractEasepayIdFromJson(txn.getRequestPayload());
        return fromRequest;
    }

    private String extractEasepayIdFromJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<>() {});
            return firstNonBlank(
                    valueAt(map, "easepayid"),
                    valueAt(map, "easepay_id"),
                    valueAt(map, "easepayId")
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private String valueAt(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val == null ? null : String.valueOf(val);
    }
}
