package com.orderplatform.orderservice.domain.policy;

import java.time.LocalDate;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.config.OrderReturnProperties;

/**
 * Derives the return window of an order.
 *
 * <p>{@code returnStartDate} is always {@code orderEndDate + 1 day}. {@code returnEndDate} is the
 * client supplied value when present, otherwise {@code orderEndDate + order.return.window-days}.
 */
@Component
public class ReturnWindowPolicy {

    private final OrderReturnProperties properties;

    public ReturnWindowPolicy(OrderReturnProperties properties) {
        this.properties = properties;
    }

    public LocalDate returnStartDate(LocalDate orderEndDate) {
        return orderEndDate.plusDays(1);
    }

    public LocalDate defaultReturnEndDate(LocalDate orderEndDate) {
        return orderEndDate.plusDays(properties.windowDays());
    }

    public int defaultReturnCount() {
        return properties.defaultMaxCount();
    }

    public OrderReturnProperties properties() {
        return properties;
    }
}
