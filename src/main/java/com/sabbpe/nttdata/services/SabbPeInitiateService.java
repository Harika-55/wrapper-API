package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.dtos.EasebuzzInitiateRequest;
import com.sabbpe.nttdata.dtos.SabbPeInitiateRequest;
import com.sabbpe.nttdata.dtos.SabbPeInitiateResponse;
import com.sabbpe.nttdata.dtos.TransactionRequest;
import com.sabbpe.nttdata.dtos.TransactionSuccessResponse;
import com.sabbpe.nttdata.enums.TransactionStatus;
import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.repositories.ClientProfileRepository;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.utils.AESUtil;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SabbPeInitiateService {

    private final MasterTransactionRepository masterTransactionRepository;
    private final ClientProfileRepository clientProfileRepository;
    private final GatewayRouterService gatewayRouterService;
    private final EasebuzzTransactionService easebuzzTransactionService;
    private final TransactionService transactionService;

    @Value("${sabbpe.easebuzz.callback-url}")
    private String easebuzzCallbackUrl;

    @Value("${ndps.product:NSE}")
    private String nttProduct;

    @Value("${ndps.currency:INR}")
    private String nttCurrency;

    @Value("${ndps.api:AUTH}")
    private String nttApi;

    @Value("${ndps.version:OTSv1.1}")
    private String nttVersion;

    @Value("${ndps.platform:FLASH}")
    private String nttPlatform;

    @Value("${sabbpe.ntt.callback-url:http://localhost:8080/sabbpe/v1/callback/nttdata}")
    private String sabbpeNttCallbackUrl;

    private static final DateTimeFormatter TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long TOKEN_TTL_MINUTES = 15;
    private static final long MAX_FUTURE_SKEW_MINUTES = 5;

    @Transactional(rollbackFor = Exception.class)
    public SabbPeInitiateResponse initiatePayment(SabbPeInitiateRequest request) throws Exception {
        log.info("SabbPe initiate request payload:\n{}", LogJsonUtil.toJson(request));

        validateRequest(request);

        MasterTransaction masterTxn = masterTransactionRepository
                .findByTransactionTokenForUpdate(request.getSabbpeToken())
                .orElseThrow(() -> new IllegalArgumentException("Token already used or invalid"));
        log.info("Loaded master_transactions row by token:\n{}", LogJsonUtil.toJson(masterTxn));

        if (!"SABBPE".equalsIgnoreCase(masterTxn.getProcessor())) {
            throw new IllegalArgumentException("Token not for SabbPe processor");
        }

        if (!masterTxn.getStatus().equals(TransactionStatus.TOKEN_GENERATED)) {
            throw new IllegalArgumentException("Token already used or invalid status: " + masterTxn.getStatus());
        }

        LocalDateTime ts = masterTxn.getTransactionTimestamp();
        LocalDateTime now = LocalDateTime.now();
        if (ts.isAfter(now.plusMinutes(MAX_FUTURE_SKEW_MINUTES))) {
            throw new IllegalArgumentException("SabbPe token timestamp is in future");
        }
        long minutesPassed = Duration.between(ts, now).toMinutes();
        if (minutesPassed >= TOKEN_TTL_MINUTES) {
            throw new IllegalArgumentException("SabbPe token expired");
        }

        // Strict one-time token usage: consume immediately so retries cannot reuse
        // the same SabbPe token even if downstream initiation fails.
        masterTxn.setStatus(TransactionStatus.INITIATED);
        log.info("master_transactions before token consume update:\n{}", LogJsonUtil.toJson(masterTxn));
        masterTxn = masterTransactionRepository.save(masterTxn);
        log.info("master_transactions after token consume update:\n{}", LogJsonUtil.toJson(masterTxn));

        Map<String, Object> merchantConfig = clientProfileRepository
                .findSabbPeMerchantByUserIdAndMerchantId(
                        masterTxn.getTransactionUserId(),
                        masterTxn.getTransactionMerchantId()
                )
                .orElseThrow(() -> new IllegalStateException("Merchant config not found"));
        log.info("Resolved merchant config:\n{}", LogJsonUtil.toJson(merchantConfig));

        String aesKey = String.valueOf(merchantConfig.get("transactionAesKey"));
        String aesIv = String.valueOf(merchantConfig.get("transactionIv"));
        String transactionPassword = String.valueOf(merchantConfig.get("transactionPassword"));

        String selectedGateway = gatewayRouterService.routeGateway(merchantConfig, masterTxn.getClientId());
        masterTxn.setSelectedGateway(selectedGateway);
        log.info("master_transactions before selected_gateway update:\n{}", LogJsonUtil.toJson(masterTxn));
        masterTxn = masterTransactionRepository.save(masterTxn);
        log.info("master_transactions after selected_gateway update:\n{}", LogJsonUtil.toJson(masterTxn));

        if ("EASEBUZZ".equalsIgnoreCase(selectedGateway)) {
            return routeToEasebuzz(masterTxn, request, aesKey, aesIv, transactionPassword);
        }

        if ("NTTDATA".equalsIgnoreCase(selectedGateway)) {
            return routeToNttData(masterTxn, request, aesKey, aesIv, transactionPassword);
        }

        throw new UnsupportedOperationException("Gateway not supported: " + selectedGateway);
    }

    private void validateRequest(SabbPeInitiateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Missing request body");
        }
        if (request.getSabbpeToken() == null || request.getSabbpeToken().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_token");
        }
        if (request.getAmount() == null) {
            throw new IllegalArgumentException("Missing amount");
        }
        if (request.getAmount() <= 0) {
            throw new IllegalArgumentException("Invalid amount");
        }
        if (request.getProductinfo() == null || request.getProductinfo().isBlank()) {
            throw new IllegalArgumentException("Missing productinfo");
        }
        if (request.getCustomer() == null) {
            throw new IllegalArgumentException("Missing customer");
        }
        if (request.getCustomer().getFirstname() == null || request.getCustomer().getFirstname().isBlank()) {
            throw new IllegalArgumentException("Missing customer.firstname");
        }
        if (request.getCustomer().getEmail() == null || request.getCustomer().getEmail().isBlank()) {
            throw new IllegalArgumentException("Missing customer.email");
        }
        if (request.getCustomer().getPhone() == null || request.getCustomer().getPhone().isBlank()) {
            throw new IllegalArgumentException("Missing customer.phone");
        }
    }

    private SabbPeInitiateResponse routeToEasebuzz(
            MasterTransaction masterTxn,
            SabbPeInitiateRequest request,
            String aesKey,
            String aesIv,
            String transactionPassword
    ) throws Exception {
        LocalDateTime ts = masterTxn.getTransactionTimestamp();
        String easebuzzTokenRawData = masterTxn.getTransactionUserId()
                + masterTxn.getTransactionMerchantId()
                + transactionPassword
                + ts.format(TS_FORMATTER)
                + "EASEBUZZ";

        String easebuzzToken = AESUtil.encrypt(easebuzzTokenRawData, aesKey, aesIv);

        masterTxn.setTransactionToken(easebuzzToken);
        masterTxn.setProcessor("EASEBUZZ");
        masterTxn.setAmountRequested(BigDecimal.valueOf(request.getAmount()));
        log.info("master_transactions before EASEBUZZ handoff update:\n{}", LogJsonUtil.toJson(masterTxn));
        masterTxn = masterTransactionRepository.save(masterTxn);
        log.info("master_transactions after EASEBUZZ handoff update:\n{}", LogJsonUtil.toJson(masterTxn));

        String txnid = "SBEBZ" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();

        EasebuzzInitiateRequest easebuzzRequest = new EasebuzzInitiateRequest();
        easebuzzRequest.setTxnid(txnid);
        easebuzzRequest.setAmount(request.getAmount().toString());
        easebuzzRequest.setProductinfo(request.getProductinfo());
        easebuzzRequest.setFirstname(request.getCustomer().getFirstname());
        easebuzzRequest.setEmail(request.getCustomer().getEmail());
        easebuzzRequest.setPhone(request.getCustomer().getPhone());

        String frontendUrl = request.getFrontendUrl() != null
                ? request.getFrontendUrl()
                : "http://localhost:5173";
        String callbackOrderRef = resolveCallbackOrderRef(masterTxn, request);

        easebuzzRequest.setUdf1(easebuzzToken);
        easebuzzRequest.setUdf2(frontendUrl);
        // Keep merchant callback order reference in callback round-trip for frontend reconciliation.
        easebuzzRequest.setUdf3(callbackOrderRef);
        // KT compliant: use existing whitelisted backend callback endpoint in UAT.
        easebuzzRequest.setSurl(easebuzzCallbackUrl);
        easebuzzRequest.setFurl(easebuzzCallbackUrl);
        log.info("Using Easebuzz callback URL for surl/furl: {}", easebuzzCallbackUrl);
        log.info("Delegating to EasebuzzTransactionService with payload:\n{}", LogJsonUtil.toJson(easebuzzRequest));

        Map<String, Object> easebuzzResponse = easebuzzTransactionService.initiatePayment(easebuzzRequest);
        log.info("Response from EasebuzzTransactionService:\n{}", LogJsonUtil.toJson(easebuzzResponse));

        String paymentUrl = String.valueOf(easebuzzResponse.getOrDefault("paymentUrl", ""));

        SabbPeInitiateResponse response = SabbPeInitiateResponse.builder()
                .status(true)
                .transactionId(masterTxn.getId())
                .merchantOrderRef(masterTxn.getMerchantOrderRef())
                .paymentUrl(paymentUrl)
                .gateway("EASEBUZZ")
                .txnid(txnid)
                .initiationStatus("INITIATED")
                .message("Payment initiated successfully")
                .build();
        log.info("SabbPe initiate response payload:\n{}", LogJsonUtil.toJson(response));
        return response;
    }

    private SabbPeInitiateResponse routeToNttData(
            MasterTransaction masterTxn,
            SabbPeInitiateRequest request,
            String aesKey,
            String aesIv,
            String transactionPassword
    ) throws Exception {
        LocalDateTime ts = masterTxn.getTransactionTimestamp();
        String nttTokenRawData = masterTxn.getTransactionUserId()
                + masterTxn.getTransactionMerchantId()
                + transactionPassword
                + ts.format(TS_FORMATTER)
                + "NTTDATA";

        String nttToken = AESUtil.encrypt(nttTokenRawData, aesKey, aesIv);

        masterTxn.setTransactionToken(nttToken);
        masterTxn.setProcessor("NTTDATA");
        masterTxn.setAmountRequested(BigDecimal.valueOf(request.getAmount()));
        log.info("master_transactions before NTTDATA handoff update:\n{}", LogJsonUtil.toJson(masterTxn));
        masterTxn = masterTransactionRepository.save(masterTxn);
        log.info("master_transactions after NTTDATA handoff update:\n{}", LogJsonUtil.toJson(masterTxn));

        TransactionRequest nttRequest = buildNttRequest(masterTxn, request, nttToken, ts);
        log.info("Delegating to TransactionService with NTT payload:\n{}", LogJsonUtil.toJson(nttRequest));
        TransactionSuccessResponse nttResponse = transactionService.initiate(nttRequest);
        log.info("Response from TransactionService:\n{}", LogJsonUtil.toJson(nttResponse));

        String paymentUrl = buildNttCheckoutUrl(masterTxn, request, nttResponse);
        String initiationStatus = nttResponse.getResponseDetails() != null
                ? nttResponse.getResponseDetails().getTxnStatusCode()
                : "INITIATED";
        String message = nttResponse.getResponseDetails() != null
                ? nttResponse.getResponseDetails().getTxnMessage()
                : "Payment initiated successfully";

        SabbPeInitiateResponse response = SabbPeInitiateResponse.builder()
                .status(true)
                .transactionId(masterTxn.getId())
                .merchantOrderRef(masterTxn.getMerchantOrderRef())
                .paymentUrl(paymentUrl)
                .gateway("NTTDATA")
                .txnid(masterTxn.getMerchantOrderRef())
                .initiationStatus(initiationStatus)
                .message(message)
                .build();
        log.info("SabbPe initiate response payload:\n{}", LogJsonUtil.toJson(response));
        return response;
    }

    private TransactionRequest buildNttRequest(
            MasterTransaction masterTxn,
            SabbPeInitiateRequest request,
            String nttToken,
            LocalDateTime ts
    ) {
        String frontendUrl = request.getFrontendUrl() != null && !request.getFrontendUrl().isBlank()
                ? request.getFrontendUrl()
                : "https://giftvouchersuat.sabbpe.com";

        TransactionRequest.Extras extras = new TransactionRequest.Extras();
        extras.setUdf6(nttToken);
        extras.setUdf7(frontendUrl);
        extras.setUdf10(resolveCallbackOrderRef(masterTxn, request));

        TransactionRequest.PayDetails payDetails = new TransactionRequest.PayDetails();
        payDetails.setAmount(request.getAmount());
        payDetails.setProduct(nttProduct);
        payDetails.setTxnCurrency(nttCurrency);

        TransactionRequest.CustDetails custDetails = new TransactionRequest.CustDetails();
        custDetails.setCustFirstName(request.getCustomer().getFirstname());
        custDetails.setCustEmail(request.getCustomer().getEmail());
        custDetails.setCustMobile(request.getCustomer().getPhone());

        TransactionRequest.HeadDetails headDetails = new TransactionRequest.HeadDetails();
        headDetails.setApi(nttApi);
        headDetails.setVersion(nttVersion);
        headDetails.setPlatform(nttPlatform);

        TransactionRequest.MerchDetails merchDetails = new TransactionRequest.MerchDetails();
        merchDetails.setMerchTxnId(masterTxn.getMerchantOrderRef());
        merchDetails.setMerchTxnDate(ts.format(TS_FORMATTER));

        TransactionRequest.PayInstrument payInstrument = new TransactionRequest.PayInstrument();
        payInstrument.setExtras(extras);
        payInstrument.setPayDetails(payDetails);
        payInstrument.setCustDetails(custDetails);
        payInstrument.setHeadDetails(headDetails);
        payInstrument.setMerchDetails(merchDetails);

        TransactionRequest nttRequest = new TransactionRequest();
        nttRequest.setPayInstrument(payInstrument);
        return nttRequest;
    }

    private String resolveCallbackOrderRef(
            MasterTransaction masterTxn,
            SabbPeInitiateRequest request
    ) {
        if (request.getEncryptedOrderRef() != null && !request.getEncryptedOrderRef().isBlank()) {
            return request.getEncryptedOrderRef().trim();
        }
        return masterTxn.getMerchantOrderRef();
    }

    private String buildNttCheckoutUrl(
            MasterTransaction masterTxn,
            SabbPeInitiateRequest request,
            TransactionSuccessResponse nttResponse
    ) {
        String email = request.getCustomer() != null ? request.getCustomer().getEmail() : "";
        String phone = request.getCustomer() != null ? request.getCustomer().getPhone() : "";
        String atomTokenId = nttResponse.getAtomTokenId() != null
                ? String.valueOf(nttResponse.getAtomTokenId())
                : "";

        return "/ntt-checkout.html"
                + "?atomTokenId=" + URLEncoder.encode(atomTokenId, StandardCharsets.UTF_8)
                + "&merchId=" + URLEncoder.encode(masterTxn.getTransactionMerchantId(), StandardCharsets.UTF_8)
                + "&custEmail=" + URLEncoder.encode(email != null ? email : "", StandardCharsets.UTF_8)
                + "&custMobile=" + URLEncoder.encode(phone != null ? phone : "", StandardCharsets.UTF_8)
                + "&returnUrl=" + URLEncoder.encode(sabbpeNttCallbackUrl, StandardCharsets.UTF_8);
    }
}
