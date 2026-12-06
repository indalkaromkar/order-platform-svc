package com.orderplatform.orderservice.api.util;

/**
 * Masks personal data so it can never reach a log file.
 */
public final class LoggingMasker {

    private LoggingMasker() {
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        if (phone.length() <= 4) {
            return "****";
        }
        return "****" + phone.substring(phone.length() - 2);
    }

    public static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return "***";
    }

    public static String maskCardLast4(String last4) {
        if (last4 == null || last4.isBlank()) {
            return null;
        }
        return "****" + last4;
    }
}
