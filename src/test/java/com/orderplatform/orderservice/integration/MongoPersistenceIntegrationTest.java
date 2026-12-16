package com.orderplatform.orderservice.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.mongodb.client.MongoClient;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.orderplatform.orderservice.domain.model.CustomerDetails;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.support.EmbeddedMongo;

/**
 * Proves the storage conventions of the service: money as Decimal128, dates as ISO strings and
 * the indexes the search relies on.
 */
@SpringBootTest
@ActiveProfiles("test")
class MongoPersistenceIntegrationTest {

    private static final String DATABASE = "order-platform-persist";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> EmbeddedMongo.connectionString() + "/" + DATABASE);
    }

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoClient mongoClient;

    private static TimeZone originalZone;

    @BeforeAll
    static void rememberTheJvmZone() {
        originalZone = TimeZone.getDefault();
    }

    @BeforeEach
    void useANonUtcJvmZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
        mongoTemplate.remove(new Query(), Order.class);
    }

    @AfterAll
    static void restoreTheJvmZone() {
        TimeZone.setDefault(originalZone);
    }

    @Test
    void storesMoneyAsDecimal128() {
        saveOrder();

        Document raw = rawDocument();

        assertThat(raw.get("totalAmount")).isInstanceOf(Decimal128.class);
        assertThat(((Decimal128) raw.get("totalAmount")).bigDecimalValue())
                .isEqualByComparingTo("4999.00");
    }

    @Test
    void storesDatesAsIsoStrings() {
        saveOrder();

        Document raw = rawDocument();

        assertThat(raw.get("orderStartDate")).isInstanceOf(String.class);
        assertThat(raw.get("orderStartDate")).isEqualTo("2026-12-06");
        assertThat(raw.get("returnEndDate")).isEqualTo("2026-12-26");
    }

    @Test
    void readsDatesBackUnchangedInANonUtcJvmZone() {
        LocalDate start = LocalDate.of(2026, 12, 6);
        LocalDate end = LocalDate.of(2026, 12, 12);

        Order order = saveOrder();

        Order reloaded = mongoTemplate.findById(order.getOrderId(), Order.class);
        assertThat(reloaded.getOrderStartDate()).isEqualTo(start);
        assertThat(reloaded.getOrderEndDate()).isEqualTo(end);
        assertThat(reloaded.getReturnStartDate()).isEqualTo(end.plusDays(1));
        assertThat(reloaded.getReturnEndDate()).isEqualTo(end.plusDays(14));
    }

    @Test
    void createsTheIndexesTheSearchReliesOn() {
        saveOrder();

        List<String> indexNames = mongoTemplate.getCollection("orders")
                .listIndexes()
                .into(new java.util.ArrayList<>())
                .stream()
                .map(index -> index.getString("name"))
                .toList();

        assertThat(indexNames).contains(
                "customer_created_at_idx",
                "status_order_end_date_idx",
                "external_reference_idx");
    }

    @Test
    void createsTheTtlIndexOfTheIdempotencyKeys() {
        List<String> indexNames = mongoTemplate.getCollection("idempotency_keys")
                .listIndexes()
                .into(new java.util.ArrayList<>())
                .stream()
                .map(index -> index.getString("name"))
                .toList();

        assertThat(indexNames).contains("idempotency_expiry_idx");
    }

    @Test
    void talksToTheConfiguredMongoInstance() {
        String uri = EmbeddedMongo.connectionString();

        assertThat(mongoTemplate.getDb().getName()).isEqualTo(DATABASE);
        assertThat(mongoClient.getClusterDescription()
                .getServerDescriptions().iterator().next().getAddress().getHost())
                .isEqualTo(uri.substring(uri.indexOf("//") + 2, uri.lastIndexOf(':')));
    }

    private Order saveOrder() {
        Order order = Order.builder()
                .orderId("ORD-STORAGE-1")
                .externalReference("CART-STORAGE-1")
                .currency("INR")
                .status(OrderStatus.CREATED)
                .orderStartDate(LocalDate.of(2026, 12, 6))
                .orderEndDate(LocalDate.of(2026, 12, 12))
                .returnStartDate(LocalDate.of(2026, 12, 13))
                .returnEndDate(LocalDate.of(2026, 12, 26))
                .returnCount(1)
                .customerDetails(CustomerDetails.builder().customerId("CUST-1").build())
                .totalAmount(new BigDecimal("4999.00"))
                .items(List.of())
                .build();
        mongoTemplate.save(order);
        return order;
    }

    private Document rawDocument() {
        return mongoTemplate.getCollection("orders")
                .find(new Document("_id", "ORD-STORAGE-1"))
                .first();
    }
}
