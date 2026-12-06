package com.orderplatform.orderservice.client;

import org.springframework.stereotype.Component;

/**
 * In-memory stand-in for the real inventory service.
 *
 * <p>STUB: replace with real inventory-service client.
 */
@Component
public class InMemoryInventoryClient implements InventoryClient {

    // STUB: replace with real inventory-service client.
    @Override
    public boolean isAvailable(String sku, int quantity) {
        return true;
    }
}
