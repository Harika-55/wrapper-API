package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * SabbPe initiation request (gateway-agnostic).
 * 
 * Contains SabbPe token from /sabbpe/v1/token response.
 * Wrapper routes to appropriate gateway (Easebuzz in Phase-1).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SabbPeInitiateRequest {

    @JsonProperty("sabbpe_token")
    private String sabbpeToken;

    private Double amount;

    private String productinfo;

    @JsonProperty("frontend_url")
    private String frontendUrl;

    @JsonProperty("encrypted_order_ref")
    private String encryptedOrderRef;

    private Customer customer;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Customer {
        private String firstname;
        private String email;
        private String phone;
    }
}
