package com.orderplatform.orderservice.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EmbeddedMongoSmokeTest {

    @Test
    void startsAnEmbeddedMongo() {
        assertThat(EmbeddedMongo.connectionString()).startsWith("mongodb://");
    }
}
