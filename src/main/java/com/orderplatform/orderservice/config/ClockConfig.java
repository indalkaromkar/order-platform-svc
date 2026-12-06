package com.orderplatform.orderservice.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;

import com.orderplatform.orderservice.service.RequestContext;

@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    /**
     * Business clock. It is pinned to the configured business time zone so "today" means the local
     * day of the order, not the UTC day.
     */
    @Bean
    public Clock clock(OrderProperties properties) {
        return Clock.system(ZoneId.of(properties.timezone()));
    }

    @Bean
    public AuditorAware<String> auditorAware() {
        return () -> java.util.Optional.of(RequestContext.callerService());
    }
}
