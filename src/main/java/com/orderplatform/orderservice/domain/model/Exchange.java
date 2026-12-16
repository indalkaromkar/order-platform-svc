package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;
import java.time.Instant;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An exchange recorded against an order. Embedded in the order document.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Exchange {

    private String exchangeId;
    private String originalItemId;
    private String originalProductId;
    private String originalSku;
    private String originalName;
    private BigDecimal originalUnitPrice;
    private BigDecimal originalDiscount;
    private BigDecimal originalTax;
    private int quantity;
    private OrderItem newItem;
    private String reasonCode;
    private String reasonText;
    private BigDecimal originalItemValue;
    private BigDecimal newItemValue;
    private BigDecimal priceDifference;
    private BigDecimal amountPaid;
    private Balance balance;
    private PaymentDetails paymentDetails;
    private Instant createdAt;
    private ExchangeStatus status;
}
