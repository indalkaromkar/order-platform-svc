package com.orderplatform.orderservice.config;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.mongodb.ConnectionString;

/**
 * Logs the MongoDB host and database the service actually talks to.
 *
 * <p>A wrong configuration key is silently ignored by Spring Boot, so the service would end up on
 * {@code localhost} without anybody noticing. The log line makes that visible. Credentials are
 * never part of the line: only the host and the database are.
 */
@Component
public class MongoConnectionLogger {

    private static final Logger log = LoggerFactory.getLogger(MongoConnectionLogger.class);

    private final String uri;

    public MongoConnectionLogger(org.springframework.core.env.Environment environment) {
        this.uri = environment.getProperty("spring.mongodb.uri", "");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logConnection() {
        if (uri.isBlank()) {
            log.warn("No spring.mongodb.uri configured");
            return;
        }
        ConnectionString connectionString = new ConnectionString(uri);
        log.info("Connected to MongoDB host '{}' database '{}'",
                String.join(",", connectionString.getHosts()), connectionString.getDatabase());
    }
}
