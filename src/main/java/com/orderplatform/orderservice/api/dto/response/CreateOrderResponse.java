package com.orderplatform.orderservice.api.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * Response of {@code POST /api/v1/orders}.
 */
public record CreateOrderResponse(
        String orderId,
        OrderStatus status,
        BigDecimal totalAmount,
        String currency,
        LocalDate returnStartDate,
        LocalDate returnEndDate,
        Instant createdAt) {
}
