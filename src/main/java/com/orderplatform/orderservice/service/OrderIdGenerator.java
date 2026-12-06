package com.orderplatform.orderservice.service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.config.OrderProperties;

/**
 * Generates the public identifiers of an order and its exchanges.
 *
 * <p>Format: {@code {prefix}-{yyyyMMdd}-{10 Crockford base-32 characters}}, for example
 * {@code ORD-20261205-7K3Q9XH2MA}. Crockford base 32 excludes I, L, O and U so an identifier can
 * never be misread.
 */
@Component
public class OrderIdGenerator {

    private static final char[] CROCKFORD_BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int TOKEN_LENGTH = 10;
    private static final String EXCHANGE_PREFIX = "EXC";

    private final SecureRandom random = new SecureRandom();
    private final String prefix;

    public OrderIdGenerator(OrderProperties properties) {
        this.prefix = properties.id().prefix();
    }

    public String nextOrderId(LocalDate date) {
        return prefix + "-" + DATE.format(date) + "-" + token();
    }

    public String nextExchangeId(LocalDate date) {
        return EXCHANGE_PREFIX + "-" + DATE.format(date) + "-" + token();
    }

    private String token() {
        StringBuilder builder = new StringBuilder(TOKEN_LENGTH);
        for (int i = 0; i < TOKEN_LENGTH; i++) {
            builder.append(CROCKFORD_BASE32[random.nextInt(CROCKFORD_BASE32.length)]);
        }
        return builder.toString();
    }
}
