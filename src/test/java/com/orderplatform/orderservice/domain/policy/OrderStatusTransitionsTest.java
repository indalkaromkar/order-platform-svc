package com.orderplatform.orderservice.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.domain.model.OrderStatus;

class OrderStatusTransitionsTest {

    private final OrderStatusTransitions transitions = new OrderStatusTransitions();

    @Test
    void allowsTheDocumentedLifecycle() {
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.CONFIRMED)).isTrue();
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.CANCELLED)).isTrue();
        assertThat(transitions.isAllowed(OrderStatus.CONFIRMED, OrderStatus.SHIPPED)).isTrue();
        assertThat(transitions.isAllowed(OrderStatus.CONFIRMED, OrderStatus.CANCELLED)).isTrue();
        assertThat(transitions.isAllowed(OrderStatus.SHIPPED, OrderStatus.DELIVERED)).isTrue();
        assertThat(transitions.isAllowed(OrderStatus.DELIVERED, OrderStatus.CLOSED)).isTrue();
    }

    @Test
    void rejectsEveryOtherTransition() {
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.SHIPPED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.DELIVERED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.CLOSED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.SHIPPED, OrderStatus.CANCELLED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.SHIPPED, OrderStatus.CONFIRMED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.DELIVERED, OrderStatus.SHIPPED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.DELIVERED, OrderStatus.CANCELLED)).isFalse();
    }

    @Test
    void allowsKeepingTheSameStatus() {
        assertThat(transitions.isAllowed(OrderStatus.CREATED, OrderStatus.CREATED)).isTrue();
    }

    @Test
    void rejectsNullStates() {
        assertThat(transitions.isAllowed(null, OrderStatus.CREATED)).isFalse();
        assertThat(transitions.isAllowed(OrderStatus.CREATED, null)).isFalse();
    }

    @Test
    void treatsCancelledAndClosedAsImmutable() {
        assertThat(transitions.isImmutable(OrderStatus.CANCELLED)).isTrue();
        assertThat(transitions.isImmutable(OrderStatus.CLOSED)).isTrue();
        assertThat(transitions.isImmutable(OrderStatus.CREATED)).isFalse();
        assertThat(transitions.isImmutable(OrderStatus.DELIVERED)).isFalse();
    }

    @Test
    void exposesTheAllowedTargets() {
        assertThat(transitions.allowedTargets(OrderStatus.CREATED))
                .containsExactlyInAnyOrder(OrderStatus.CONFIRMED, OrderStatus.CANCELLED);
        assertThat(transitions.allowedTargets(OrderStatus.CLOSED)).isEmpty();
    }
}
