package com.sabbpe.nttdata.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Stub: UPI Deeplink Portal Request (Phase-1 not supported).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpiDeeplinkPortalRequest {

    @JsonProperty("mode")
    private String mode;

    @JsonProperty("reference_id")
    private String referenceId;

    private Double amount;

    private String description;
}
