package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;
import java.time.Instant;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Payment details. Only tokens and masked values are stored - never a PAN, CVV or full UPI/bank
 * credential.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentDetails {

    private PaymentMethod method;
    private PaymentStatus status;
    private BigDecimal amount;
    private String currency;
    private String transactionRef;
    private String paymentToken;
    private String cardBrand;
    private String cardLast4;
    private Instant paidAt;
}
