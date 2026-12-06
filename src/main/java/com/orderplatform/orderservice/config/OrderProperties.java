package com.orderplatform.orderservice.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Business configuration bound from the {@code order.*} configuration namespace.
 *
 * <p>{@code order.return.*} and {@code order.exchange.*} are bound by {@link OrderReturnProperties}
 * and {@link OrderExchangeProperties}: {@code return} is a Java keyword and therefore cannot be
 * used as a record component name.
 */
@ConfigurationProperties(prefix = "order")
@Validated
public record OrderProperties(
        @NotBlank String timezone,
        @Valid Id id,
        @Valid Payment payment) {

    public record Id(@NotBlank String prefix) {
    }

    public record Payment(boolean strictAmountMatch) {
    }
}
