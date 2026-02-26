package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response after successful token generation.
 * 
 * Token is valid for 15 minutes.
 * Use this token for subsequent /sabbpe/v1/initiate request.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SabbPeTokenResponse {

    private Boolean status;

    @JsonProperty("transaction_id")
    private String transactionId;

    @JsonProperty("sabbpe_token")
    private String sabbpeToken;

    @JsonProperty("token_expiry_minutes")
    private Integer tokenExpiryMinutes;

    private String message;

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;
}
