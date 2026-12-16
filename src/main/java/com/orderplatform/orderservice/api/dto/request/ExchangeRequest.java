package com.orderplatform.orderservice.api.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/orders/{orderId}/exchanges}.
 */
public record ExchangeRequest(
        @NotBlank(message = "originalItemId is required")
        @Size(max = 64) String originalItemId,

        @Min(value = 1, message = "quantity must be at least 1")
        int quantity,

        /** Currency of the replacement item. Defaults to the currency of the order. */
        @Size(max = 3)
        String currency,

        @NotBlank(message = "reasonCode is required")
        @Size(max = 64) String reasonCode,

        @Size(max = 512) String reasonText,

        @NotNull(message = "newItem is required")
        @Valid
        OrderItemRequest newItem,

        @Valid
        PaymentDetailsRequest paymentDetails) {
}
