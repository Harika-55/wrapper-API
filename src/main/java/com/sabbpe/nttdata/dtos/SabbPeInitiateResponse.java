package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response after initiating a SabbPe payment.
 * 
 * Contains payment_url for merchant to redirect customer to.
 * Gateway details are abstracted from merchant.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SabbPeInitiateResponse {

    private Boolean status;

    @JsonProperty("transaction_id")
    private String transactionId;

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;

    @JsonProperty("payment_url")
    private String paymentUrl;

    private String gateway;

    private String txnid;

    @JsonProperty("initiation_status")
    private String initiationStatus;

    private String message;
}
