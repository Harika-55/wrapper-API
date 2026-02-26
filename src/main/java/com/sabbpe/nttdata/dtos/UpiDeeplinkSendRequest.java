package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Stub: UPI Deeplink Send Request (Phase-1 not supported).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpiDeeplinkSendRequest {

    @JsonProperty("reference_id")
    private String referenceId;

    @JsonProperty("phone_number")
    private String phoneNumber;

    private String message;

    @JsonProperty("deeplink_url")
    private String deeplinkUrl;
}
