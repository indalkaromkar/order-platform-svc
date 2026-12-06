package com.orderplatform.orderservice.api.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.orderplatform.orderservice.domain.model.CustomerDetails;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * Full representation of an order.
 */
public record OrderResponse(
        String orderId,
        Long version,
        OrderStatus status,
        String externalReference,
        String currency,
        LocalDate orderStartDate,
        LocalDate orderEndDate,
        LocalDate returnStartDate,
        LocalDate returnEndDate,
        int returnCount,
        int returnsUsed,
        CustomerDetails customerDetails,
        PaymentDetailsResponse paymentDetails,
        List<OrderItem> items,
        BigDecimal totalAmount,
        FinancialSummary financialSummary,
        List<ExchangeSummary> exchanges,
        Instant createdAt,
        Instant updatedAt,
        Instant deliveredAt,
        String createdBy) {
}
