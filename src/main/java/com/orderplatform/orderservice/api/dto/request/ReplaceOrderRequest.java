package com.orderplatform.orderservice.api.dto.request;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * Body of {@code PUT /api/v1/orders/{orderId}}: every client-writable field is replaced.
 */
public record ReplaceOrderRequest(
        String externalReference,

        @NotBlank(message = "currency is required")
        @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be an ISO-4217 code")
        String currency,

        @NotNull(message = "orderStartDate is required")
        LocalDate orderStartDate,

        @NotNull(message = "orderEndDate is required")
        LocalDate orderEndDate,

        LocalDate returnStartDate,

        LocalDate returnEndDate,

        Integer returnCount,

        OrderStatus status,

        @NotNull(message = "customerDetails is required")
        @Valid
        CustomerDetailsRequest customerDetails,

        @Valid
        PaymentDetailsRequest paymentDetails,

        @NotEmpty(message = "items must contain at least one item")
        @Valid
        List<OrderItemRequest> items) implements OrderWriteRequest {
}
