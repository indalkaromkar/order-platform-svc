package com.orderplatform.orderservice.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * Search and atomic update operations that cannot be expressed with the derived repository
 * interface.
 */
public interface OrderRepositoryCustom {

    Page<Order> search(String customerId,
                        OrderStatus status,
                        Instant createdFrom,
                        Instant createdTo,
                        String externalReference,
                        Pageable pageable);

    /**
     * Applies an exchange to a single order document in one atomic update.
     *
     * <p>The update only matches when the order still has the expected version and still has a
     * return left, so two concurrent exchanges can never both pass the limit.
     *
     * @return the updated order, or {@code null} when the guard did not match
     */
    Order applyExchange(String orderId,
                        long expectedVersion,
                        int maxReturns,
                        List<Exchange> exchanges,
                        List<OrderItem> items,
                        FinancialSummary financialSummary,
                        Instant updatedAt);
}
