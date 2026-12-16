package com.orderplatform.orderservice.service;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

@Component
public class OrderMetrics {

    private final MeterRegistry registry;

    public OrderMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void orderCreated() {
        Counter.builder("orders.created").register(registry).increment();
    }

    public void orderExchanged() {
        Counter.builder("orders.exchanged").register(registry).increment();
    }

    public void orderRejected(String reason) {
        Counter.builder("orders.rejected").tag("reason", reason).register(registry).increment();
    }
}
