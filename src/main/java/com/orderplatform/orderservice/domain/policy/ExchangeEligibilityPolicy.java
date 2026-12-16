package com.orderplatform.orderservice.domain.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.config.OrderExchangeProperties;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * Decides whether an exchange is allowed.
 *
 * <p>Every check is evaluated, so a caller receives all failures at once instead of fixing them one
 * request at a time.
 */
@Component
public class ExchangeEligibilityPolicy {

    public static final String ORDER_NOT_DELIVERED = "ORDER_NOT_DELIVERED";
    public static final String OUTSIDE_EXCHANGE_WINDOW = "OUTSIDE_EXCHANGE_WINDOW";
    public static final String EXCHANGE_LIMIT_REACHED = "EXCHANGE_LIMIT_REACHED";
    public static final String ITEM_NOT_EXCHANGEABLE = "ITEM_NOT_EXCHANGEABLE";
    public static final String QUANTITY_EXCEEDS_AVAILABLE = "QUANTITY_EXCEEDS_AVAILABLE";
    public static final String RE_EXCHANGE_NOT_ALLOWED = "RE_EXCHANGE_NOT_ALLOWED";
    public static final String NEW_ITEM_NOT_SIMILAR = "NEW_ITEM_NOT_SIMILAR";

    /** A single failed check. */
    public record Violation(String code, String field, String message) {
    }

    /** Outcome of an eligibility evaluation. */
    public record Result(List<Violation> violations) {

        public boolean eligible() {
            return violations.isEmpty();
        }
    }

    private final OrderExchangeProperties properties;

    public ExchangeEligibilityPolicy(OrderExchangeProperties properties) {
        this.properties = properties;
    }

    public Result evaluate(Order order,
                           String originalItemId,
                           int quantity,
                           OrderItem newItem,
                           String newItemCurrency,
                           LocalDate today) {
        List<Violation> violations = new ArrayList<>();

        if (order.getStatus() != OrderStatus.DELIVERED) {
            violations.add(new Violation(ORDER_NOT_DELIVERED, "status",
                    "Order must be DELIVERED to be exchanged but was " + order.getStatus()));
        }

        if (!withinWindow(order, today)) {
            violations.add(new Violation(OUTSIDE_EXCHANGE_WINDOW, "returnStartDate",
                    "Today " + today + " is outside the exchange window [" + order.getReturnStartDate() + ", "
                            + order.getReturnEndDate() + "]"));
        }

        if (order.getReturnsUsed() >= order.getReturnCount()) {
            violations.add(new Violation(EXCHANGE_LIMIT_REACHED, "returnCount",
                    "All " + order.getReturnCount() + " permitted return/exchange action(s) have been used"));
        }

        OrderItem original = findItem(order, originalItemId);
        if (original == null) {
            violations.add(new Violation(ITEM_NOT_EXCHANGEABLE, "originalItemId",
                    "Item '" + originalItemId + "' does not exist on this order"));
        } else {
            if (!original.isExchangeable()) {
                violations.add(new Violation(ITEM_NOT_EXCHANGEABLE, "originalItemId",
                        "Item '" + originalItemId + "' is not exchangeable"));
            }
            if (quantity > original.availableForExchange()) {
                violations.add(new Violation(QUANTITY_EXCEEDS_AVAILABLE, "quantity",
                        "Only " + original.availableForExchange() + " of item '" + originalItemId + "' can still be exchanged"));
            }
            if (original.getSource() == ItemSource.EXCHANGE && !properties.allowReExchange()) {
                violations.add(new Violation(RE_EXCHANGE_NOT_ALLOWED, "originalItemId",
                        "An item received through an exchange cannot be exchanged again"));
            }
            violations.addAll(similarityViolations(original, newItem, newItemCurrency, order.getCurrency()));
        }

        return new Result(List.copyOf(violations));
    }

    /**
     * The exchange window is currently derived from the scheduled dates. The check lives in one
     * method so the basis can later switch to the actual {@code deliveredAt}.
     */
    private boolean withinWindow(Order order, LocalDate today) {
        return order.getReturnStartDate() != null
                && order.getReturnEndDate() != null
                && !today.isBefore(order.getReturnStartDate())
                && !today.isAfter(order.getReturnEndDate());
    }

    private List<Violation> similarityViolations(OrderItem original, OrderItem newItem, String newItemCurrency,
                                                 String orderCurrency) {
        List<Violation> violations = new ArrayList<>();

        if (newItem == null) {
            violations.add(new Violation(NEW_ITEM_NOT_SIMILAR, "newItem", "A replacement item is required"));
            return violations;
        }

        if (!Objects.equals(original.getCategory(), newItem.getCategory())) {
            violations.add(new Violation(NEW_ITEM_NOT_SIMILAR, "newItem.category",
                    "Replacement item must have the same category ('" + original.getCategory() + "')"));
        }

        if (!Objects.equals(orderCurrency, newItemCurrency)) {
            violations.add(new Violation(NEW_ITEM_NOT_SIMILAR, "newItem.currency",
                    "Replacement item currency '" + newItemCurrency + "' must match the order currency '"
                            + orderCurrency + "'"));
        }

        Set<String> variantKeys = properties.variantKeys();
        Map<String, Object> originalSpecs = original.getSpecifications() == null ? Map.of() : original.getSpecifications();
        Map<String, Object> newSpecs = newItem.getSpecifications() == null ? Map.of() : newItem.getSpecifications();

        for (Map.Entry<String, Object> entry : originalSpecs.entrySet()) {
            String key = entry.getKey();
            if (!newSpecs.containsKey(key)) {
                continue;
            }
            if (isVariantKey(key, variantKeys)) {
                continue;
            }
            if (!valuesEqual(entry.getValue(), newSpecs.get(key))) {
                violations.add(new Violation(NEW_ITEM_NOT_SIMILAR, "newItem.specifications." + key,
                        "Specification '" + key + "' must not differ between the original and the replacement item"));
            }
        }

        return violations;
    }

    private boolean isVariantKey(String key, Set<String> variantKeys) {
        if (variantKeys == null) {
            return false;
        }
        return variantKeys.stream().anyMatch(variant -> variant.equalsIgnoreCase(key));
    }

    private boolean valuesEqual(Object left, Object right) {
        if (left == null || right == null) {
            return Objects.equals(left, right);
        }
        if (left instanceof Number leftNumber && right instanceof Number rightNumber) {
            return toBigDecimal(leftNumber).compareTo(toBigDecimal(rightNumber)) == 0;
        }
        return Objects.equals(String.valueOf(left), String.valueOf(right));
    }

    private BigDecimal toBigDecimal(Number number) {
        return number instanceof BigDecimal decimal ? decimal : new BigDecimal(number.toString());
    }

    private OrderItem findItem(Order order, String itemId) {
        if (itemId == null || order.getItems() == null) {
            return null;
        }
        return order.getItems().stream()
                .filter(item -> itemId.equals(item.getItemId()))
                .findFirst()
                .orElse(null);
    }
}
