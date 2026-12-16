package com.orderplatform.orderservice.api.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

import com.orderplatform.orderservice.domain.model.PaymentMethod;
import com.orderplatform.orderservice.domain.model.PaymentStatus;

/**
 * Payment details as returned to callers. The payment token is deliberately not echoed back.
 */
public record PaymentDetailsResponse(
        PaymentMethod method,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        String transactionRef,
        String cardBrand,
        String cardLast4,
        Instant paidAt) {
}
