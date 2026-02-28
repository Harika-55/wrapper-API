package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
public class SabbPeRefundRequest {

    @JsonProperty("sabbpe_userid")
    private String sabbpeUserId;

    @JsonProperty("sabbpe_merchantid")
    private String sabbpeMerchantId;

    @JsonProperty("sabbpe_password")
    private String sabbpePassword;

    @JsonProperty("transaction_id")
    private String transactionId;

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;

    @JsonProperty("refund_amount")
    private Double refundAmount;

    @JsonProperty("reason")
    private String reason;
}
