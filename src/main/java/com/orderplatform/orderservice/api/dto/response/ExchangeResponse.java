package com.orderplatform.orderservice.api.dto.response;

import java.math.BigDecimal;

import com.orderplatform.orderservice.domain.model.Balance;
import com.orderplatform.orderservice.domain.model.ExchangeStatus;

/**
 * Response of {@code POST /api/v1/orders/{orderId}/exchanges} and of the exchange list endpoint.
 */
public record ExchangeResponse(
        String exchangeId,
        String orderId,
        ExchangeStatus status,
        BigDecimal originalItemValue,
        BigDecimal newItemValue,
        BigDecimal priceDifference,
        BigDecimal amountPaid,
        Balance balance,
        int returnsUsed,
        int returnsRemaining) {
}
