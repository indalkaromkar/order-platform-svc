package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Money still owed by, or owed to, the customer after an exchange.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Balance {

    private BigDecimal amount;
    private String currency;
    private BalanceDirection direction;

    public static Balance none(String currency) {
        return Balance.builder()
                .amount(BigDecimal.ZERO.setScale(2))
                .currency(currency)
                .direction(BalanceDirection.NONE)
                .build();
    }
}
