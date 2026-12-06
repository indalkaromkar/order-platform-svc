package com.orderplatform.orderservice.service;

/**
 * Per-request caller identity, populated by {@code RequestIdFilter}.
 *
 * <p>Held in a {@link ThreadLocal}; with virtual threads each request gets its own thread, so the
 * value cannot leak between requests.
 */
public final class RequestContext {

    public static final String CALLER_SERVICE_HEADER = "X-Caller-Service";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String UNKNOWN_CALLER = "unknown";

    private static final ThreadLocal<String> CALLER_SERVICE = new ThreadLocal<>();
    private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();

    private RequestContext() {
    }

    public static void set(String callerService, String requestId) {
        CALLER_SERVICE.set(callerService);
        REQUEST_ID.set(requestId);
    }

    public static void clear() {
        CALLER_SERVICE.remove();
        REQUEST_ID.remove();
    }

    public static String callerService() {
        String value = CALLER_SERVICE.get();
        return value == null || value.isBlank() ? UNKNOWN_CALLER : value;
    }

    public static String requestId() {
        String value = REQUEST_ID.get();
        return value == null ? "" : value;
    }
}
