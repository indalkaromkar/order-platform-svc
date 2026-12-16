package com.orderplatform.orderservice.api.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

import com.orderplatform.orderservice.domain.model.Balance;
import com.orderplatform.orderservice.domain.model.ExchangeStatus;

/**
 * Exchange record as embedded in the order representation.
 */
public record ExchangeSummary(
        String exchangeId,
        String originalItemId,
        int quantity,
        String reasonCode,
        String reasonText,
        BigDecimal priceDifference,
        BigDecimal amountPaid,
        Balance balance,
        ExchangeStatus status,
        Instant createdAt) {
}
