package com.orderplatform.orderservice.exception;

import java.util.List;
import java.util.Map;

import lombok.Getter;

/**
 * One or more business rules were violated. Every violation is reported at once.
 */
@Getter
public class BusinessValidationException extends RuntimeException {

    private final List<Violation> violations;
    private final Map<String, Object> details;

    public BusinessValidationException(List<Violation> violations) {
        this(violations, Map.of());
    }

    public BusinessValidationException(List<Violation> violations, Map<String, Object> details) {
        super(violations.isEmpty() ? "Business rule violated" : violations.get(0).message());
        this.violations = List.copyOf(violations);
        this.details = details;
    }
}
