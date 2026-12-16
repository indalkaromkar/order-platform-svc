package com.orderplatform.orderservice.exception;

/**
 * A single failed validation rule, reported in the {@code violations[]} array of a problem
 * response.
 */
public record Violation(String field, String code, String message) {
}
