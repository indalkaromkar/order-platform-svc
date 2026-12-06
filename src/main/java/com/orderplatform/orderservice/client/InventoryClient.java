package com.orderplatform.orderservice.client;

/**
 * Availability check against the inventory service.
 */
public interface InventoryClient {

    /**
     * @param sku      the SKU that should be available
     * @param quantity the number of units required
     * @return {@code true} when the requested quantity can be reserved
     */
    boolean isAvailable(String sku, int quantity);
}
