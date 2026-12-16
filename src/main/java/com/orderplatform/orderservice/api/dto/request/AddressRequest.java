package com.orderplatform.orderservice.api.dto.request;

import jakarta.validation.constraints.Size;

public record AddressRequest(
        @Size(max = 256) String line1,
        @Size(max = 256) String line2,
        @Size(max = 128) String city,
        @Size(max = 128) String state,
        @Size(max = 32) String postalCode,
        @Size(max = 2) String country) {
}
