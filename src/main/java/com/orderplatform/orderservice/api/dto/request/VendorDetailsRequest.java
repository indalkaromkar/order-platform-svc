package com.orderplatform.orderservice.api.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record VendorDetailsRequest(
        @Size(max = 64) String vendorId,
        @Size(max = 256) String vendorName,
        @Size(max = 128) String vendorSku,
        @Email(message = "contactEmail must be a valid address")
        @Size(max = 254) String contactEmail,
        @Size(max = 64) String fulfilmentCenter) {
}
