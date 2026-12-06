package com.orderplatform.orderservice.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.orderplatform.orderservice.domain.model.CustomerDetails;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.IdempotencyKey;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.domain.model.PaymentDetails;
import com.orderplatform.orderservice.domain.model.PaymentMethod;
import com.orderplatform.orderservice.domain.model.PaymentStatus;
import com.orderplatform.orderservice.repository.OrderRepository;
import com.orderplatform.orderservice.support.EmbeddedMongo;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderLifecycleIntegrationTest {

    private static final String DATABASE = "order-platform-it";
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> EmbeddedMongo.connectionString() + "/" + DATABASE);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private OrderRepository orderRepository;

    private LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(ZONE);
        mongoTemplate.remove(new Query(), Order.class);
        mongoTemplate.remove(new Query(), IdempotencyKey.class);
    }

    @Test
    void runsTheWholeLifecycleOfAnOrder() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/orders")
                        .header("X-Caller-Service", "checkout-service")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("CART-IT-LIFECYCLE")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andReturn();

        String orderId = json(created, "orderId");

        mockMvc.perform(get("/api/v1/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.totalAmount").value(4999.00))
                .andExpect(jsonPath("$.returnStartDate").value(today.plusDays(7).toString()))
                .andExpect(jsonPath("$.returnEndDate").value(today.plusDays(20).toString()))
                .andExpect(jsonPath("$.createdBy").value("checkout-service"));

        mockMvc.perform(patch("/api/v1/orders/" + orderId)
                        .contentType("application/merge-patch+json")
                        .content("{\"customerDetails\":{\"phone\":\"+919811111111\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerDetails.phone").value("+919811111111"));

        mockMvc.perform(put("/api/v1/orders/" + orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replaceBody("CART-IT-LIFECYCLE", "CONFIRMED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(put("/api/v1/orders/" + orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replaceBody("CART-IT-LIFECYCLE", "SHIPPED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED"));

        mockMvc.perform(put("/api/v1/orders/" + orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replaceBody("CART-IT-LIFECYCLE", "DELIVERED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.deliveredAt").exists());

        mockMvc.perform(put("/api/v1/orders/" + orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replaceBody("CART-IT-LIFECYCLE", "SHIPPED")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    void replaysAnIdempotentCreate() throws Exception {
        String body = createBody("CART-IT-IDEMPOTENT");

        MvcResult first = mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "key-lifecycle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult second = mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "key-lifecycle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(json(second, "orderId")).isEqualTo(json(first, "orderId"));
        assertThat(mongoTemplate.count(new Query(), Order.class)).isEqualTo(1);
    }

    @Test
    void exchangesAnItemAndStoresTheMoney() throws Exception {
        String orderId = seedDeliveredOrder("CART-IT-EXCHANGE", 2);

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/exchanges")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exchangeBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.originalItemValue").value(4999.00))
                .andExpect(jsonPath("$.newItemValue").value(5339.00))
                .andExpect(jsonPath("$.priceDifference").value(340.00))
                .andExpect(jsonPath("$.amountPaid").value(500.00))
                .andExpect(jsonPath("$.balance.direction").value("REFUND_TO_CUSTOMER"))
                .andExpect(jsonPath("$.balance.amount").value(160.00))
                .andExpect(jsonPath("$.returnsUsed").value(1))
                .andExpect(jsonPath("$.returnsRemaining").value(1));

        mockMvc.perform(get("/api/v1/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exchanges.length()").value(1))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.returnsUsed").value(1));

        Order stored = mongoTemplate.findById(orderId, Order.class);
        assertThat(stored).isNotNull();
        assertThat(stored.getExchanges()).hasSize(1);
        assertThat(stored.getReturnsUsed()).isEqualTo(1);
        assertThat(stored.getItems()).hasSize(2);
        assertThat(stored.getItems().get(0).getExchangedQuantity()).isEqualTo(1);
    }

    @Test
    void rejectsAnExchangeThatIsNotPaidFor() throws Exception {
        String orderId = seedDeliveredOrder("CART-IT-UNPAID", 2);

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/exchanges")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exchangeBody().replace("\"amount\": 500.00", "\"amount\": 10.00")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.violations[0].code").value("EXCHANGE_PAYMENT_INSUFFICIENT"))
                .andExpect(jsonPath("$.outstandingAmount").exists())
                .andExpect(jsonPath("$.priceDifference").exists());

        Order stored = mongoTemplate.findById(orderId, Order.class);
        assertThat(stored.getExchanges()).isEmpty();
        assertThat(stored.getReturnsUsed()).isZero();
    }

    @Test
    void letsOnlyOneOfTwoConcurrentExchangesThrough() throws Exception {
        String orderId = seedDeliveredOrder("CART-IT-RACE", 1);

        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<Void> exchange = () -> {
            start.await(10, TimeUnit.SECONDS);
            MvcResult result = mockMvc.perform(post("/api/v1/orders/" + orderId + "/exchanges")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(exchangeBody()))
                    .andReturn();
            if (result.getResponse().getStatus() == 201) {
                created.incrementAndGet();
            } else {
                conflicts.incrementAndGet();
            }
            return null;
        };

        try {
            Future<Void> first = pool.submit(exchange);
            Future<Void> second = pool.submit(exchange);
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(created.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);

        Order stored = mongoTemplate.findById(orderId, Order.class);
        assertThat(stored).isNotNull();
        assertThat(stored.getReturnsUsed()).isEqualTo(1);
        assertThat(stored.getExchanges()).hasSize(1);
    }

    /**
     * Stores a delivered order whose return window is already open. The window starts the day
     * after the scheduled order end date, so an order that was just created cannot be exchanged
     * yet.
     */
    private String seedDeliveredOrder(String externalReference, int returnCount) {
        OrderItem item = OrderItem.builder()
                .itemId("ITM-1")
                .productId("P-100")
                .sku("TSHIRT-BLK-M")
                .name("Cotton T-Shirt")
                .category("APPAREL")
                .quantity(1)
                .unitPrice(new BigDecimal("4499.00"))
                .discount(BigDecimal.ZERO)
                .tax(new BigDecimal("500.00"))
                .exchangeable(true)
                .returnable(true)
                .exchangedQuantity(0)
                .source(ItemSource.ORDER)
                .specifications(Map.of("color", "black", "size", "M", "fit", "regular"))
                .build();

        Order order = Order.builder()
                .orderId("ORD-IT-" + externalReference)
                .externalReference(externalReference)
                .currency("INR")
                .status(OrderStatus.DELIVERED)
                .orderStartDate(today.minusDays(20))
                .orderEndDate(today.minusDays(10))
                .returnStartDate(today.minusDays(9))
                .returnEndDate(today.plusDays(4))
                .returnCount(returnCount)
                .returnsUsed(0)
                .customerDetails(CustomerDetails.builder().customerId("CUST-IT").build())
                .paymentDetails(PaymentDetails.builder()
                        .method(PaymentMethod.CARD)
                        .status(PaymentStatus.CAPTURED)
                        .amount(new BigDecimal("4999.00"))
                        .currency("INR")
                        .build())
                .items(List.of(item))
                .totalAmount(new BigDecimal("4999.00"))
                .financialSummary(FinancialSummary.of(new BigDecimal("4999.00"), new BigDecimal("4999.00")))
                .deliveredAt(Instant.now())
                .build();

        orderRepository.save(order);
        return order.getOrderId();
    }

    private String json(MvcResult result, String field) {
        try {
            return new tools.jackson.databind.json.JsonMapper()
                    .readTree(result.getResponse().getContentAsString())
                    .at("/" + field).asText();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String createBody(String externalReference) {
        return """
                {
                  "externalReference": "%s",
                  "currency": "INR",
                  "orderStartDate": "%s",
                  "orderEndDate": "%s",
                  "returnCount": 1,
                  "customerDetails": {"customerId": "CUST-IT", "email": "asha@example.com"},
                  "paymentDetails": {
                    "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR",
                    "transactionRef": "TXN-IT-1", "cardBrand": "VISA", "cardLast4": "4242"
                  },
                  "items": [{
                    "productId": "P-100", "sku": "TSHIRT-BLK-M", "name": "Cotton T-Shirt", "category": "APPAREL",
                    "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00,
                    "specifications": {"color": "black", "size": "M", "fit": "regular"}
                  }]
                }
                """.formatted(externalReference, today, today.plusDays(6));
    }

    private String replaceBody(String externalReference, String status) {
        return """
                {
                  "externalReference": "%s",
                  "currency": "INR",
                  "orderStartDate": "%s",
                  "orderEndDate": "%s",
                  "returnCount": 1,
                  "status": "%s",
                  "customerDetails": {"customerId": "CUST-IT", "email": "asha@example.com"},
                  "paymentDetails": {
                    "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR",
                    "transactionRef": "TXN-IT-1", "cardBrand": "VISA", "cardLast4": "4242"
                  },
                  "items": [{
                    "itemId": "ITM-1", "productId": "P-100", "sku": "TSHIRT-BLK-M", "name": "Cotton T-Shirt",
                    "category": "APPAREL", "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00,
                    "specifications": {"color": "black", "size": "M", "fit": "regular"}
                  }]
                }
                """.formatted(externalReference, today, today.plusDays(6), status);
    }

    private String exchangeBody() {
        return """
                {
                  "originalItemId": "ITM-1",
                  "quantity": 1,
                  "reasonCode": "SIZE_MISMATCH",
                  "reasonText": "Too tight",
                  "newItem": {
                    "productId": "P-101", "sku": "TSHIRT-BLK-L", "name": "Cotton T-Shirt (L)", "category": "APPAREL",
                    "quantity": 1, "unitPrice": 4799.00, "discount": 0.00, "tax": 540.00,
                    "specifications": {"color": "black", "size": "L", "fit": "regular"}
                  },
                  "paymentDetails": {
                    "method": "UPI", "amount": 500.00, "currency": "INR",
                    "transactionRef": "TXN-IT-EX", "paymentToken": "tok_def456"
                  }
                }
                """;
    }
}
