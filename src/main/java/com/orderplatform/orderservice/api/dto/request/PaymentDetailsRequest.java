package com.orderplatform.orderservice.api.dto.request;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import com.orderplatform.orderservice.domain.model.PaymentMethod;
import com.orderplatform.orderservice.domain.model.PaymentStatus;

/**
 * Payment details. Only tokens and masked values are accepted - never a PAN, CVV or full
 * UPI/bank credential.
 *
 * <p>{@code status} is optional: an exchange payment only carries the method, the amount and a
 * reference. A missing status is stored as {@link PaymentStatus#PENDING}.
 */
public record PaymentDetailsRequest(
        @NotNull(message = "payment method is required")
        PaymentMethod method,

        PaymentStatus status,

        @PositiveOrZero(message = "payment amount must not be negative")
        BigDecimal amount,

        @Size(max = 3) String currency,

        @Size(max = 128) String transactionRef,

        @Size(max = 256) String paymentToken,

        @Size(max = 32) String cardBrand,

        @Size(max = 4) String cardLast4,

        Instant paidAt) {
}
