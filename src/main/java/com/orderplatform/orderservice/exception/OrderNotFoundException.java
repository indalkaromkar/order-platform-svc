package com.orderplatform.orderservice.exception;

public class OrderNotFoundException extends RuntimeException {

    public static final String CODE = "ORDER_NOT_FOUND";

    private final String orderId;

    public OrderNotFoundException(String orderId) {
        super("Order '" + orderId + "' was not found");
        this.orderId = orderId;
    }

    public String getOrderId() {
        return orderId;
    }
}
