package com.orderplatform.orderservice.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.config.OrderReturnProperties;

class ReturnWindowPolicyTest {

    private final ReturnWindowPolicy policy = new ReturnWindowPolicy(new OrderReturnProperties(14, 1));

    @Test
    void derivesTheReturnStartDateAsTheDayAfterTheOrderEnd() {
        assertThat(policy.returnStartDate(LocalDate.of(2026, 12, 12))).isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void derivesTheDefaultReturnEndDateFromTheConfiguredWindow() {
        assertThat(policy.defaultReturnEndDate(LocalDate.of(2026, 12, 12))).isEqualTo(LocalDate.of(2026, 12, 26));
    }

    @Test
    void usesTheConfiguredDefaultReturnCount() {
        assertThat(policy.defaultReturnCount()).isEqualTo(1);
    }

    @Test
    void exposesTheConfiguration() {
        assertThat(policy.properties().windowDays()).isEqualTo(14);
    }
}
