package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class SabbPeStatusResponse {

    private Boolean status;
    private String message;
    private String gateway;

    @JsonProperty("transaction_id")
    private String transactionId;

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;

    @JsonProperty("txnid")
    private String txnid;

    @JsonProperty("payment_status")
    private String paymentStatus;

    @JsonProperty("gateway_status_code")
    private String gatewayStatusCode;

    @JsonProperty("gateway_status_message")
    private String gatewayStatusMessage;

    @JsonProperty("callback_forwarded")
    private Boolean callbackForwarded;

    @JsonProperty("amount")
    private String amount;

    @JsonProperty("currency")
    private String currency;
}
