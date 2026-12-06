package com.orderplatform.orderservice.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.DeserializationFeature;

@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    /**
     * Unknown JSON properties are rejected so a typo in a request body fails loudly instead of
     * being silently ignored.
     */
    @Bean
    public JsonMapperBuilderCustomizer strictDeserializationCustomizer() {
        return builder -> builder.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }
}
