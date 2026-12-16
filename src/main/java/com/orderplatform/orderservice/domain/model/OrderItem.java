package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A single line of an order. {@code exchangedQuantity} and {@code source} are server managed.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class OrderItem {

    private String itemId;
    private String productId;
    private String sku;
    private String name;
    private String category;
    private int quantity;
    private BigDecimal unitPrice;
    private BigDecimal discount;
    private BigDecimal tax;
    private boolean exchangeable;
    private boolean returnable;
    private int exchangedQuantity;
    private ItemSource source;
    private Map<String, Object> specifications;
    private VendorDetails vendorDetails;

    public OrderItem withItemId(String newItemId) {
        return toBuilder().itemId(newItemId).build();
    }

    public OrderItem withExchangedQuantity(int newExchangedQuantity) {
        return toBuilder().exchangedQuantity(newExchangedQuantity).build();
    }

    public OrderItem withSource(ItemSource newSource) {
        return toBuilder().source(newSource).build();
    }

    public OrderItem withExchangeable(boolean newExchangeable) {
        return toBuilder().exchangeable(newExchangeable).build();
    }

    public OrderItem withQuantity(int newQuantity) {
        return toBuilder().quantity(newQuantity).build();
    }

    /** Quantity still available for exchange. */
    public int availableForExchange() {
        return quantity - exchangedQuantity;
    }
}
