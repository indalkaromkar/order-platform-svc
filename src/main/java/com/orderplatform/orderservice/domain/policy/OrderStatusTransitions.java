package com.orderplatform.orderservice.domain.policy;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * The order lifecycle. A transition that is not listed here is rejected with
 * {@code 409 INVALID_STATUS_TRANSITION}.
 */
@Component
public class OrderStatusTransitions {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = allowed();

    public boolean isAllowed(OrderStatus from, OrderStatus to) {
        if (from == null || to == null) {
            return false;
        }
        if (from == to) {
            return true;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public Set<OrderStatus> allowedTargets(OrderStatus from) {
        return ALLOWED.getOrDefault(from, Set.of());
    }

    /** Cancelled and closed orders can no longer be changed. */
    public boolean isImmutable(OrderStatus status) {
        return status == OrderStatus.CANCELLED || status == OrderStatus.CLOSED;
    }

    private static Map<OrderStatus, Set<OrderStatus>> allowed() {
        Map<OrderStatus, Set<OrderStatus>> map = new EnumMap<>(OrderStatus.class);
        map.put(OrderStatus.CREATED, EnumSet.of(OrderStatus.CONFIRMED, OrderStatus.CANCELLED));
        map.put(OrderStatus.CONFIRMED, EnumSet.of(OrderStatus.SHIPPED, OrderStatus.CANCELLED));
        map.put(OrderStatus.SHIPPED, EnumSet.of(OrderStatus.DELIVERED));
        map.put(OrderStatus.DELIVERED, EnumSet.of(OrderStatus.CLOSED));
        map.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
        map.put(OrderStatus.CLOSED, EnumSet.noneOf(OrderStatus.class));
        return map;
    }
}
