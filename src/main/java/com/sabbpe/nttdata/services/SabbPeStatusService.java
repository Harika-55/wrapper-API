package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.dtos.SabbPeStatusRequest;
import com.sabbpe.nttdata.dtos.SabbPeStatusResponse;
import com.sabbpe.nttdata.models.EasebuzzTransaction;
import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.models.NttTransaction;
import com.sabbpe.nttdata.repositories.ClientProfileRepository;
import com.sabbpe.nttdata.repositories.EasebuzzTransactionRepository;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.repositories.NttTransactionRepository;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SabbPeStatusService {

    private final ClientProfileRepository clientProfileRepository;
    private final MasterTransactionRepository masterTransactionRepository;
    private final EasebuzzTransactionRepository easebuzzTransactionRepository;
    private final NttTransactionRepository nttTransactionRepository;

    public SabbPeStatusResponse fetchStatus(SabbPeStatusRequest request) {
        log.info("SABBPE /status request payload:\n{}", LogJsonUtil.toJson(request));

        validateRequest(request);

        Map<String, Object> merchant = clientProfileRepository
                .findSabbPeMerchantByUserIdAndMerchantId(
                        request.getSabbpeUserId(),
                        request.getSabbpeMerchantId()
                )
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
        String txnid = masterTxn.getMerchantOrderRef();
        String gatewayStatusCode = null;
        String gatewayStatusMessage = null;

        if ("EASEBUZZ".equalsIgnoreCase(gateway)) {
            Optional<EasebuzzTransaction> easebuzzOpt =
                    easebuzzTransactionRepository.findByMasterTransactionId(masterTxn.getId());
            if (easebuzzOpt.isPresent()) {
                EasebuzzTransaction easebuzz = easebuzzOpt.get();
                txnid = firstNonBlank(easebuzz.getTxnid(), txnid);
                gatewayStatusCode = firstNonBlank(easebuzz.getStatus(), null);
                gatewayStatusMessage = firstNonBlank(
                        easebuzz.getErrorMessage(),
                        easebuzz.getErrorText(),
                        easebuzz.getUnmappedStatus()
                );
            }
        } else if ("NTTDATA".equalsIgnoreCase(gateway)) {
            Optional<NttTransaction> nttOpt = nttTransactionRepository.findByMasterTransactionId(masterTxn.getId());
            if (nttOpt.isPresent()) {
                NttTransaction ntt = nttOpt.get();
                txnid = firstNonBlank(ntt.getMerchTxnId(), txnid);
                gatewayStatusCode = firstNonBlank(ntt.getGatewayStatusCode(), null);
                gatewayStatusMessage = firstNonBlank(
                        ntt.getGatewayStatusMessage(),
                        ntt.getGatewayStatusDescription()
                );
            }
        }

        SabbPeStatusResponse response = SabbPeStatusResponse.builder()
                .status(true)
                .message("Status fetched successfully")
                .gateway(gateway)
                .transactionId(masterTxn.getId())
                .merchantOrderRef(masterTxn.getMerchantOrderRef())
                .txnid(txnid)
                .paymentStatus(masterTxn.getStatus() != null ? masterTxn.getStatus().name() : null)
                .gatewayStatusCode(gatewayStatusCode)
                .gatewayStatusMessage(gatewayStatusMessage)
                .callbackForwarded(masterTxn.isCallbackForwarded())
                .amount(amountAsString(masterTxn.getAmountFinal(), masterTxn.getAmountRequested()))
                .currency(masterTxn.getCurrency())
                .build();

        log.info("SABBPE /status response payload:\n{}", LogJsonUtil.toJson(response));
        return response;
    }

    private MasterTransaction resolveMasterTransaction(SabbPeStatusRequest request, String clientId) {
        if (!isBlank(request.getTransactionId())) {
            MasterTransaction byId = masterTransactionRepository
                    .findById(request.getTransactionId())
                    .orElseThrow(() -> new IllegalArgumentException("Transaction not found"));
            if (!clientId.equals(byId.getClientId())) {
                throw new IllegalArgumentException("Transaction does not belong to this merchant");
            }
            return byId;
        }

        MasterTransaction byOrder = masterTransactionRepository
                .findTopByClientIdAndMerchantOrderRefOrderByInitiatedAtDesc(clientId, request.getMerchantOrderRef())
                .orElseThrow(() -> new IllegalArgumentException("Transaction not found"));
        if (!clientId.equals(byOrder.getClientId())) {
            throw new IllegalArgumentException("Transaction does not belong to this merchant");
        }
        return byOrder;
    }

    private void validateRequest(SabbPeStatusRequest request) {
        if (isBlank(request.getSabbpeUserId())) {
            throw new IllegalArgumentException("Missing sabbpe_userid");
        }
        if (isBlank(request.getSabbpeMerchantId())) {
            throw new IllegalArgumentException("Missing sabbpe_merchantid");
        }
        if (isBlank(request.getSabbpePassword())) {
            throw new IllegalArgumentException("Missing sabbpe_password");
        }
        if (isBlank(request.getTransactionId()) && isBlank(request.getMerchantOrderRef())) {
            throw new IllegalArgumentException("Provide transaction_id or merchant_order_ref");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (!isBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private String amountAsString(BigDecimal amountFinal, BigDecimal amountRequested) {
        BigDecimal amount = amountFinal != null ? amountFinal : amountRequested;
        return amount != null ? amount.toPlainString() : null;
    }
}
