package com.orderplatform.orderservice.api.dto.request;

import java.math.BigDecimal;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record OrderItemRequest(
        @Size(max = 64) String itemId,

        @NotBlank(message = "productId is required")
        @Size(max = 64) String productId,

        @NotBlank(message = "sku is required")
        @Size(max = 128) String sku,

        @NotBlank(message = "name is required")
        @Size(max = 256) String name,

        @NotBlank(message = "category is required")
        @Size(max = 64) String category,

        @Min(value = 1, message = "quantity must be at least 1")
        int quantity,

        @NotNull(message = "unitPrice is required")
        @DecimalMin(value = "0.00", message = "unitPrice must not be negative")
        BigDecimal unitPrice,

        @DecimalMin(value = "0.00", message = "discount must not be negative")
        BigDecimal discount,

        @DecimalMin(value = "0.00", message = "tax must not be negative")
        BigDecimal tax,

        Boolean exchangeable,

        Boolean returnable,

        Map<String, Object> specifications,

        @Valid VendorDetailsRequest vendorDetails) {
}
