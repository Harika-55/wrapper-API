package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.dtos.EasebuzzInitiateRequest;
import com.sabbpe.nttdata.dtos.SabbPeInitiateRequest;
import com.sabbpe.nttdata.dtos.SabbPeInitiateResponse;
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

    @Value("${sabbpe.easebuzz.callback-url}")
    private String easebuzzCallbackUrl;

    private static final DateTimeFormatter TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Transactional
    public SabbPeInitiateResponse initiatePayment(SabbPeInitiateRequest request) throws Exception {
        log.info("SabbPe initiate request payload:\n{}", LogJsonUtil.toJson(request));

        if (request.getSabbpeToken() == null || request.getSabbpeToken().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_token");
        }

        MasterTransaction masterTxn = masterTransactionRepository
                .findByTransactionToken(request.getSabbpeToken())
                .orElseThrow(() -> new IllegalArgumentException("Invalid sabbpe_token"));
        log.info("Loaded master_transactions row by token:\n{}", LogJsonUtil.toJson(masterTxn));

        if (!"SABBPE".equalsIgnoreCase(masterTxn.getProcessor())) {
            throw new IllegalArgumentException("Token not for SabbPe processor");
        }

        if (!masterTxn.getStatus().equals(TransactionStatus.TOKEN_GENERATED)) {
            throw new IllegalArgumentException("Token already used or invalid status: " + masterTxn.getStatus());
        }

        LocalDateTime ts = masterTxn.getTransactionTimestamp();
        long minutesPassed = Duration.between(ts, LocalDateTime.now()).toMinutes();
        if (minutesPassed >= 15) {
            throw new IllegalArgumentException("SabbPe token expired");
        }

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

        throw new UnsupportedOperationException("Gateway not supported: " + selectedGateway);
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

        easebuzzRequest.setUdf1(easebuzzToken);
        easebuzzRequest.setUdf2(frontendUrl);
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
}
