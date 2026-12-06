package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.config.OrderProperties;

class OrderIdGeneratorTest {

    private final OrderIdGenerator generator = new OrderIdGenerator(
            new OrderProperties("Asia/Kolkata", new OrderProperties.Id("ORD"), new OrderProperties.Payment(true)));

    @Test
    void createsAnOrderIdWithThePrefixTheDateAndATenCharacterToken() {
        String orderId = generator.nextOrderId(LocalDate.of(2026, 12, 5));

        assertThat(orderId).matches("ORD-20261205-[0-9A-HJKMNP-TV-Z]{10}");
    }

    @Test
    void createsAnExchangeIdWithTheExchangePrefix() {
        String exchangeId = generator.nextExchangeId(LocalDate.of(2026, 12, 13));

        assertThat(exchangeId).matches("EXC-20261213-[0-9A-HJKMNP-TV-Z]{10}");
    }

    @Test
    void neverRepeatsAnIdentifier() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            ids.add(generator.nextOrderId(LocalDate.of(2026, 12, 5)));
        }

        assertThat(ids).hasSize(500);
    }

    @Test
    void excludesTheAmbiguousCharactersOfCrockfordBase32() {
        String token = generator.nextOrderId(LocalDate.of(2026, 12, 5)).substring(tokenOffset());

        assertThat(token).doesNotContain("I").doesNotContain("L").doesNotContain("O").doesNotContain("U");
    }

    private int tokenOffset() {
        return "ORD-20261205-".length();
    }
}
