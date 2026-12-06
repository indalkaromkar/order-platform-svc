package com.orderplatform.orderservice.exception;

import java.util.Map;

import lombok.Getter;

/**
 * A request that conflicts with the current state of the order: an illegal status transition, a
 * stale version, or an order that can no longer be modified.
 */
@Getter
public class ConflictException extends RuntimeException {

    private final String code;
    private final Map<String, Object> details;

    public ConflictException(String code, String message) {
        this(code, message, Map.of());
    }

    public ConflictException(String code, String message, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.details = details;
    }
}
