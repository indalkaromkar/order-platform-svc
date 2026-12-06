package com.orderplatform.orderservice.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.config.OrderExchangeProperties;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;

class ExchangeEligibilityPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final ExchangeEligibilityPolicy policy =
            new ExchangeEligibilityPolicy(new OrderExchangeProperties(false, Set.of("size", "color", "fit")));

    @Test
    void acceptsAValidExchange() {
        ExchangeEligibilityPolicy.Result result = policy.evaluate(deliveredOrder(), "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.eligible()).isTrue();
        assertThat(result.violations()).isEmpty();
    }

    @Test
    void rejectsAnOrderThatIsNotDelivered() {
        Order order = deliveredOrder();
        order.setStatus(OrderStatus.SHIPPED);

        ExchangeEligibilityPolicy.Result result = policy.evaluate(order, "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.ORDER_NOT_DELIVERED);
    }

    @Test
    void rejectsAnExchangeOutsideTheReturnWindow() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, newItem(), "INR", TODAY.plusDays(30));

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.OUTSIDE_EXCHANGE_WINDOW);
    }

    @Test
    void rejectsAnExchangeBeforeTheWindowOpens() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, newItem(), "INR", TODAY.minusDays(30));

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.OUTSIDE_EXCHANGE_WINDOW);
    }

    @Test
    void rejectsAnExchangeWhenAllReturnsAreUsed() {
        Order order = deliveredOrder();
        order.setReturnsUsed(2);

        ExchangeEligibilityPolicy.Result result = policy.evaluate(order, "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.EXCHANGE_LIMIT_REACHED);
    }

    @Test
    void rejectsAnUnknownOriginalItem() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-99", 1, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.ITEM_NOT_EXCHANGEABLE);
    }

    @Test
    void rejectsAnItemThatIsNotExchangeable() {
        Order order = deliveredOrder();
        order.getItems().get(0).setExchangeable(false);

        ExchangeEligibilityPolicy.Result result = policy.evaluate(order, "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.ITEM_NOT_EXCHANGEABLE);
    }

    @Test
    void rejectsAQuantityAboveTheAvailableQuantity() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 3, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.QUANTITY_EXCEEDS_AVAILABLE);
    }

    @Test
    void rejectsAReExchangeOfAnItemThatCameFromAnExchange() {
        Order order = deliveredOrder();
        order.getItems().get(0).setSource(ItemSource.EXCHANGE);

        ExchangeEligibilityPolicy.Result result = policy.evaluate(order, "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.RE_EXCHANGE_NOT_ALLOWED);
    }

    @Test
    void allowsAReExchangeWhenItIsSwitchedOn() {
        ExchangeEligibilityPolicy lenient =
                new ExchangeEligibilityPolicy(new OrderExchangeProperties(true, Set.of("size", "color", "fit")));
        Order order = deliveredOrder();
        order.getItems().get(0).setSource(ItemSource.EXCHANGE);

        ExchangeEligibilityPolicy.Result result = lenient.evaluate(order, "ITM-1", 1, newItem(), "INR", TODAY);

        assertThat(result.eligible()).isTrue();
    }

    @Test
    void rejectsAReplacementOfAnotherCategory() {
        OrderItem replacement = newItem();
        replacement.setCategory("SHOES");

        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, replacement, "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.NEW_ITEM_NOT_SIMILAR);
    }

    @Test
    void rejectsAReplacementInAnotherCurrency() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, newItem(), "USD", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.NEW_ITEM_NOT_SIMILAR);
    }

    @Test
    void rejectsAReplacementWithADifferentNonVariantSpecification() {
        OrderItem replacement = newItem();
        replacement.setSpecifications(Map.of("color", "black", "size", "L", "weight", 100));

        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, replacement, "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.NEW_ITEM_NOT_SIMILAR);
    }

    @Test
    void acceptsAReplacementThatDiffersOnlyInAVariantKey() {
        OrderItem replacement = newItem();
        replacement.setSpecifications(Map.of("color", "blue", "size", "L", "fit", "slim"));

        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, replacement, "INR", TODAY);

        assertThat(result.eligible()).isTrue();
    }

    @Test
    void rejectsAMissingReplacementItem() {
        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, null, "INR", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.NEW_ITEM_NOT_SIMILAR);
    }

    @Test
    void reportsEveryFailedCheckAtOnce() {
        Order order = deliveredOrder();
        order.setStatus(OrderStatus.CREATED);
        order.setReturnsUsed(5);

        ExchangeEligibilityPolicy.Result result = policy.evaluate(order, "ITM-1", 9, null, "USD", TODAY);

        assertThat(result.violations()).extracting(ExchangeEligibilityPolicy.Violation::code)
                .contains(ExchangeEligibilityPolicy.ORDER_NOT_DELIVERED,
                        ExchangeEligibilityPolicy.EXCHANGE_LIMIT_REACHED,
                        ExchangeEligibilityPolicy.QUANTITY_EXCEEDS_AVAILABLE,
                        ExchangeEligibilityPolicy.NEW_ITEM_NOT_SIMILAR);
    }

    @Test
    void comparesNumericSpecificationsByValue() {
        OrderItem replacement = newItem();
        replacement.setSpecifications(Map.of("color", "black", "size", "L", "weight", 200));

        ExchangeEligibilityPolicy.Result result =
                policy.evaluate(deliveredOrder(), "ITM-1", 1, replacement, "INR", TODAY);

        assertThat(result.eligible()).isTrue();
    }

    private Order deliveredOrder() {
        OrderItem item = OrderItem.builder()
                .itemId("ITM-1")
                .productId("P-100")
                .sku("TSHIRT-BLK-M")
                .name("Cotton T-Shirt")
                .category("APPAREL")
                .quantity(2)
                .unitPrice(new java.math.BigDecimal("4499.00"))
                .discount(java.math.BigDecimal.ZERO)
                .tax(new java.math.BigDecimal("500.00"))
                .exchangeable(true)
                .returnable(true)
                .exchangedQuantity(0)
                .source(ItemSource.ORDER)
                .specifications(Map.of("color", "black", "size", "M", "weight", 200))
                .build();

        return Order.builder()
                .orderId("ORD-1")
                .status(OrderStatus.DELIVERED)
                .currency("INR")
                .returnStartDate(TODAY.minusDays(5))
                .returnEndDate(TODAY.plusDays(5))
                .returnCount(2)
                .returnsUsed(0)
                .items(List.of(item))
                .build();
    }

    private OrderItem newItem() {
        return OrderItem.builder()
                .itemId("ITM-2")
                .productId("P-101")
                .sku("TSHIRT-BLK-L")
                .name("Cotton T-Shirt (L)")
                .category("APPAREL")
                .quantity(1)
                .unitPrice(new java.math.BigDecimal("4799.00"))
                .discount(java.math.BigDecimal.ZERO)
                .tax(new java.math.BigDecimal("540.00"))
                .exchangeable(false)
                .returnable(false)
                .exchangedQuantity(0)
                .source(ItemSource.EXCHANGE)
                .specifications(Map.of("color", "black", "size", "L", "weight", 200))
                .build();
    }
}
