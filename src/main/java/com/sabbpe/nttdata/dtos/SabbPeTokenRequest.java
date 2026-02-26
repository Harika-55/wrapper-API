package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request to generate SabbPe authentication token.
 * 
 * Merchant credentials are validated against client_profile.
 * Token expiry: 15 minutes from timestamp.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SabbPeTokenRequest {

    @JsonProperty("sabbpe_userid")
    private String sabbpeUserId;

    @JsonProperty("sabbpe_merchantid")
    private String sabbpeMerchantId;

    @JsonProperty("sabbpe_password")
    private String sabbpePassword;

    @JsonProperty("timestamp")
    private String timestamp;  // Format: yyyy-MM-dd HH:mm:ss

    @JsonProperty("merchant_order_ref")
    private String merchantOrderRef;
}
