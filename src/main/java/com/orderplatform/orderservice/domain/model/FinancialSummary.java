package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Server managed money summary of an order.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinancialSummary {

    private BigDecimal orderTotal;
    private BigDecimal amountPaid;
    private BigDecimal refundDue;
    private BigDecimal amountOutstanding;

    public static FinancialSummary of(BigDecimal orderTotal, BigDecimal amountPaid) {
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        BigDecimal paid = amountPaid == null ? zero : amountPaid;
        BigDecimal outstanding = orderTotal.subtract(paid).max(zero);
        return FinancialSummary.builder()
                .orderTotal(orderTotal)
                .amountPaid(paid)
                .refundDue(zero)
                .amountOutstanding(outstanding)
                .build();
    }
}
