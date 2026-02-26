package com.sabbpe.nttdata.models;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "client_profile")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ClientProfile {

    @Id
    @Column(name = "client_id")
    private String clientId;

    // Transaction credentials (reused by SabbPe wrapper)
    @Column(name = "transaction_userid", length = 64)
    private String transactionUserId;

    @Column(name = "transaction_merchantid", length = 64)
    private String transactionMerchantId;

    @Column(name = "transaction_password", length = 255)
    private String transactionPassword;

    @Column(name = "transaction_aes_key", columnDefinition = "TEXT")
    private String transactionAesKey;

    @Column(name = "transaction_iv", columnDefinition = "TEXT")
    private String transactionIv;

    // Customer contact info (for lookups)
    @Column(name = "client_email", length = 255)
    private String clientEmail;

    @Column(name = "client_mobile", length = 20)
    private String clientMobile;

    // NTT Data credentials
    @Column(name = "ntt_userid", length = 64)
    private String nttUserId;

    @Column(name = "ntt_merchantid", length = 64)
    private String nttMerchantId;

    @Column(name = "ntt_password", length = 255)
    private String nttPassword;

    // SabbPe Gateway Configuration (Phase-1)
    @Column(name = "merchant_callback_url", columnDefinition = "TEXT")
    private String merchantCallbackUrl;

    @Column(name = "gateway_priority", length = 32)
    private String gatewayPriority;  // AUTO, EASEBUZZ, NTTDATA

    @Column(name = "is_easebuzz_enabled")
    private Boolean isEasebuzzEnabled;

    @Column(name = "is_ntt_enabled")
    private Boolean isNttEnabled;
}
