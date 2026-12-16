package com.orderplatform.orderservice.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.domain.model.OrderItem;

class PriceCalculatorTest {

    private final PriceCalculator calculator = new PriceCalculator();

    @Test
    void computesTheLineValueAsQuantityTimesPriceMinusDiscountPlusTax() {
        BigDecimal value = calculator.lineValue(3, new BigDecimal("100.00"), new BigDecimal("10.00"),
                new BigDecimal("5.00"));

        assertThat(value).isEqualByComparingTo("295.00");
    }

    @Test
    void treatsNullDiscountAndTaxAsZero() {
        BigDecimal value = calculator.lineValue(2, new BigDecimal("19.99"), null, null);

        assertThat(value).isEqualByComparingTo("39.98");
    }

    @Test
    void keepsScaleTwo() {
        BigDecimal value = calculator.lineValue(1, new BigDecimal("10.005"), BigDecimal.ZERO, BigDecimal.ZERO);

        assertThat(value).isEqualByComparingTo("10.01");
        assertThat(value.scale()).isEqualTo(2);
    }

    @Test
    void roundsHalfUp() {
        BigDecimal value = calculator.lineValue(3, new BigDecimal("0.335"), BigDecimal.ZERO, BigDecimal.ZERO);

        assertThat(value).isEqualByComparingTo("1.02");
    }

    @Test
    void computesThePerUnitNetPriceOfAnItem() {
        OrderItem item = OrderItem.builder()
                .quantity(3)
                .unitPrice(new BigDecimal("100.00"))
                .discount(new BigDecimal("10.00"))
                .tax(new BigDecimal("5.00"))
                .build();

        assertThat(calculator.perUnitNetPrice(item)).isEqualByComparingTo("98.33");
    }

    @Test
    void rejectsAPerUnitPriceOfANonPositiveQuantity() {
        OrderItem item = OrderItem.builder().quantity(0).unitPrice(new BigDecimal("10.00")).build();

        assertThatThrownBy(() -> calculator.perUnitNetPrice(item))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("quantity must be positive");
    }

    @Test
    void sumsTheLineValuesOfAllItems() {
        OrderItem first = OrderItem.builder()
                .quantity(2).unitPrice(new BigDecimal("100.00")).discount(BigDecimal.ZERO).tax(BigDecimal.ZERO)
                .build();
        OrderItem second = OrderItem.builder()
                .quantity(1).unitPrice(new BigDecimal("50.00")).discount(BigDecimal.ZERO).tax(BigDecimal.ZERO)
                .build();

        assertThat(calculator.orderTotal(List.of(first, second))).isEqualByComparingTo("250.00");
    }

    @Test
    void returnsZeroForAnEmptyOrder() {
        assertThat(calculator.orderTotal(List.of())).isEqualByComparingTo("0.00");
    }

    @Test
    void normalisesNullToZero() {
        assertThat(calculator.scale(null)).isEqualByComparingTo("0.00");
    }

    @Test
    void neverUsesDoublePrecision() {
        BigDecimal value = calculator.lineValue(3, new BigDecimal("0.10"), BigDecimal.ZERO, BigDecimal.ZERO);

        assertThat(value).isEqualByComparingTo("0.30");
        assertThat(value.toPlainString()).isEqualTo("0.30");
    }
}
