package com.orderplatform.orderservice.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import com.orderplatform.orderservice.OrderPlatformSvcApplication;

/**
 * The production profile has no default for the connection details: the app must refuse to start
 * instead of silently talking to a local MongoDB.
 */
class ProdProfileStartupTest {

    @Test
    void failsToStartWithoutAMongoUri() {
        assertThatThrownBy(() -> startProdWithoutMongoUri())
                .rootCause()
                .hasMessageContaining("MONGODB_URI");
    }

    private void startProdWithoutMongoUri() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new MapPropertySource("systemEnvironment", Map.of()));

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(OrderPlatformSvcApplication.class)
                .profiles("prod")
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .environment(environment)
                .run()) {
            assertThat(context.isActive()).isFalse();
        }
    }
}
