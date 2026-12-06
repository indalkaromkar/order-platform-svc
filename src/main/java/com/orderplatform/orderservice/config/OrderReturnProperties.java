package com.orderplatform.orderservice.config;

import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Return window rules bound from {@code order.return.*}.
 */
@ConfigurationProperties(prefix = "order.return")
@Validated
public record OrderReturnProperties(
        @Min(0) int windowDays,
        @Min(0) int defaultMaxCount) {
}
