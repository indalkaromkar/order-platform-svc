package com.orderplatform.orderservice.config;

import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Exchange rules bound from {@code order.exchange.*}.
 *
 * <p>{@code variantKeys} are the specification keys that are allowed to differ between the original
 * and the replacement item. The default is declared in code so the shipped YAML files stay unchanged.
 */
@ConfigurationProperties(prefix = "order.exchange")
@Validated
public record OrderExchangeProperties(
        boolean allowReExchange,
        @DefaultValue({"size", "color", "fit"}) Set<String> variantKeys) {
}
