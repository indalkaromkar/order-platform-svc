package com.orderplatform.orderservice.domain.policy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.domain.model.OrderItem;

/**
 * All money arithmetic of the service. Every amount is a {@link BigDecimal} with scale 2 and
 * {@link RoundingMode#HALF_UP}. {@code double} is never used for money.
 */
@Component
public class PriceCalculator {

    public static final int SCALE = 2;

    /** {@code quantity * unitPrice - discount + tax}. */
    public BigDecimal lineValue(int quantity, BigDecimal unitPrice, BigDecimal discount, BigDecimal tax) {
        BigDecimal gross = scale(unitPrice).multiply(BigDecimal.valueOf(quantity));
        return gross.subtract(scale(discount)).add(scale(tax)).setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** Line value of an item. */
    public BigDecimal lineValue(OrderItem item) {
        return lineValue(item.getQuantity(), item.getUnitPrice(), item.getDiscount(), item.getTax());
    }

    /** Net price of a single unit: {@code lineValue / quantity}, rounded half up to scale 2. */
    public BigDecimal perUnitNetPrice(OrderItem item) {
        if (item.getQuantity() <= 0) {
            throw new IllegalArgumentException("quantity must be positive to compute a unit price");
        }
        return lineValue(item).divide(BigDecimal.valueOf(item.getQuantity()), SCALE, RoundingMode.HALF_UP);
    }

    /** Sum of the line values of all items. */
    public BigDecimal orderTotal(List<OrderItem> items) {
        BigDecimal total = BigDecimal.ZERO.setScale(SCALE);
        for (OrderItem item : items) {
            total = total.add(lineValue(item));
        }
        return total.setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** Normalises a value to scale 2, treating {@code null} as zero. */
    public BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(SCALE) : value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
