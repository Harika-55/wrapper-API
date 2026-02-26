package com.sabbpe.nttdata.services;

import com.sabbpe.nttdata.dtos.SabbPeTokenRequest;
import com.sabbpe.nttdata.dtos.SabbPeTokenResponse;
import com.sabbpe.nttdata.enums.TransactionStatus;
import com.sabbpe.nttdata.models.MasterTransaction;
import com.sabbpe.nttdata.repositories.ClientProfileRepository;
import com.sabbpe.nttdata.repositories.MasterTransactionRepository;
import com.sabbpe.nttdata.utils.AESUtil;
import com.sabbpe.nttdata.utils.LogJsonUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SabbPeTokenService {

    private final ClientProfileRepository clientProfileRepository;
    private final MasterTransactionRepository masterTransactionRepository;

    private static final DateTimeFormatter TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Transactional
    public SabbPeTokenResponse generateToken(SabbPeTokenRequest request) throws Exception {
        log.info("SabbPe token request payload:\n{}", LogJsonUtil.toJson(request));

        if (request.getSabbpeUserId() == null || request.getSabbpeUserId().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_userid");
        }
        if (request.getSabbpeMerchantId() == null || request.getSabbpeMerchantId().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_merchantid");
        }
        if (request.getSabbpePassword() == null || request.getSabbpePassword().isBlank()) {
            throw new IllegalArgumentException("Missing sabbpe_password");
        }
        if (request.getTimestamp() == null || request.getTimestamp().isBlank()) {
            throw new IllegalArgumentException("Missing timestamp");
        }

        LocalDateTime txnTimestamp;
        try {
            txnTimestamp = LocalDateTime.parse(request.getTimestamp(), TS_FORMATTER);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid timestamp format. Expected: yyyy-MM-dd HH:mm:ss");
        }

        Optional<Map<String, Object>> merchantData = clientProfileRepository
                .findSabbPeMerchantByUserIdAndMerchantId(
                        request.getSabbpeUserId(),
                        request.getSabbpeMerchantId()
                );

        if (merchantData.isEmpty()) {
            throw new IllegalArgumentException("Invalid merchant credentials");
        }

        Map<String, Object> merchant = merchantData.get();
        log.info("Resolved merchant config:\n{}", LogJsonUtil.toJson(merchant));

        String dbPassword = String.valueOf(merchant.get("transactionPassword"));
        String aesKey = String.valueOf(merchant.get("transactionAesKey"));
        String aesIv = String.valueOf(merchant.get("transactionIv"));
        String clientId = String.valueOf(merchant.get("clientId"));

        if (!request.getSabbpePassword().equals(dbPassword)) {
            throw new IllegalArgumentException("Invalid merchant credentials");
        }

        String tokenRawData = request.getSabbpeUserId()
                + request.getSabbpeMerchantId()
                + request.getSabbpePassword()
                + txnTimestamp.format(TS_FORMATTER)
                + "SABBPE";

        String sabbpeToken = AESUtil.encrypt(tokenRawData, aesKey, aesIv);

        String merchantOrderRef = request.getMerchantOrderRef() != null
                ? request.getMerchantOrderRef()
                : "ORDER-" + System.currentTimeMillis();

        MasterTransaction masterTxn = MasterTransaction.builder()
                .orderReference(merchantOrderRef)
                .transactionToken(sabbpeToken)
                .transactionTimestamp(txnTimestamp)
                .transactionUserId(request.getSabbpeUserId())
                .transactionMerchantId(request.getSabbpeMerchantId())
                .clientId(clientId)
                .status(TransactionStatus.TOKEN_GENERATED)
                .processor("SABBPE")
                .currency("INR")
                .merchantOrderRef(merchantOrderRef)
                .amountRequested(BigDecimal.ZERO)
                .callbackForwarded(false)
                .build();

        log.info("master_transactions row before save:\n{}", LogJsonUtil.toJson(masterTxn));
        MasterTransaction savedTxn = masterTransactionRepository.save(masterTxn);
        log.info("master_transactions row after save:\n{}", LogJsonUtil.toJson(savedTxn));

        SabbPeTokenResponse response = SabbPeTokenResponse.builder()
                .status(true)
                .transactionId(savedTxn.getId())
                .sabbpeToken(sabbpeToken)
                .tokenExpiryMinutes(15)
                .merchantOrderRef(merchantOrderRef)
                .message("Token generated successfully")
                .build();

        log.info("SabbPe token response payload:\n{}", LogJsonUtil.toJson(response));
        return response;
    }
}
