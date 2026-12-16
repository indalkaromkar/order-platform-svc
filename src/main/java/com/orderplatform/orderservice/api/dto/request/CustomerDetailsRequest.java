package com.orderplatform.orderservice.api.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerDetailsRequest(
        @NotBlank(message = "customerId is required")
        @Size(max = 64, message = "customerId must not exceed 64 characters")
        String customerId,

        @Size(max = 128) String firstName,
        @Size(max = 128) String lastName,

        @Email(message = "email must be a valid address")
        @Size(max = 254) String email,

        @Size(max = 32) String phone,

        @Valid AddressRequest billingAddress,
        @Valid AddressRequest shippingAddress) {
}
