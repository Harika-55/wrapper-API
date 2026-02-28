package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class SabbPeRefundResponse {

    private Boolean status;
    private String message;
    private String gateway;

    @JsonProperty("transaction_id")
    private String transactionId;

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;

    private String txnid;

    @JsonProperty("refund_status")
    private String refundStatus;

    @JsonProperty("gateway_status_code")
    private String gatewayStatusCode;

    @JsonProperty("gateway_response")
    private String gatewayResponse;
}
