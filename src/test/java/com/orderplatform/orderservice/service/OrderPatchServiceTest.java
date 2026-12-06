package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapperImpl;
import com.orderplatform.orderservice.config.OrderProperties;
import com.orderplatform.orderservice.config.OrderReturnProperties;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.domain.policy.OrderStatusTransitions;
import com.orderplatform.orderservice.domain.policy.PriceCalculator;
import com.orderplatform.orderservice.domain.policy.ReturnWindowPolicy;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.repository.OrderRepository;
import com.orderplatform.orderservice.support.TestFixtures;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class OrderPatchServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private OrderMetrics metrics;

    private JsonMapper jsonMapper;
    private OrderPatchService patchService;

    @BeforeEach
    void setUp() {
        jsonMapper = JsonMapper.builder().build();
        ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
        OrderMapperImpl mapper = new OrderMapperImpl();
        OrderProperties orderProperties = new OrderProperties("Asia/Kolkata", new OrderProperties.Id("ORD"),
                new OrderProperties.Payment(true));
        OrderService orderService = new OrderService(
                orderRepository,
                mapper,
                new PriceCalculator(),
                new ReturnWindowPolicy(new OrderReturnProperties(14, 1)),
                new OrderStatusTransitions(),
                new OrderIdGenerator(orderProperties),
                idempotencyService,
                metrics,
                orderProperties,
                Clock.fixed(NOW, ZONE),
                validatorFactory.getValidator(),
                jsonMapper);
        patchService = new OrderPatchService(orderService, new JsonMergePatchEngine(jsonMapper), mapper, jsonMapper);
    }

    @Test
    void patchesASingleFieldOfAnOrder() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = patchService.patch(order.getOrderId(), json("{\"externalReference\":\"CART-999\"}"), null);

        assertThat(response.externalReference()).isEqualTo("CART-999");
        assertThat(response.orderId()).isEqualTo(order.getOrderId());
    }

    @Test
    void patchesANestedFieldOfAnOrder() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = patchService.patch(order.getOrderId(),
                json("{\"customerDetails\":{\"email\":\"new@example.com\"}}"), null);

        assertThat(response.customerDetails().getEmail()).isEqualTo("new@example.com");
        assertThat(response.customerDetails().getCustomerId()).isEqualTo("CUST-1001");
    }

    @Test
    void patchesASingleItemByItsItemId() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = patchService.patch(order.getOrderId(),
                json("{\"items\":[{\"itemId\":\"ITM-1\",\"name\":\"Cotton T-Shirt v2\"}]}"), null);

        assertThat(response.items()).singleElement()
                .satisfies(item -> assertThat(item.getName()).isEqualTo("Cotton T-Shirt v2"));
        assertThat(response.items().get(0).getQuantity()).isEqualTo(2);
    }

    @Test
    void rejectsAPatchOfAnImmutableField() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(), json("{\"orderId\":\"ORD-1\"}"), null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("IMMUTABLE_FIELD"));
        verify(orderRepository, never()).save(any());
    }

    @Test
    void rejectsAPatchOfAnImmutableItemField() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(),
                json("{\"items\":[{\"itemId\":\"ITM-1\",\"exchangedQuantity\":1}]}"), null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("IMMUTABLE_FIELD"));
    }

    @Test
    void rejectsAPatchOfAnUnknownItem() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(),
                json("{\"items\":[{\"itemId\":\"ITM-99\",\"quantity\":1}]}"), null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("UNKNOWN_ITEM_ID"));
    }

    @Test
    void rejectsTheRemovalOfTheItems() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(), json("{\"items\":null}"), null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ITEMS_NOT_REMOVABLE"));
    }

    @Test
    void rejectsAPatchThatIsNotAJsonObject() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(), json("[1,2]"), null))
                .isInstanceOf(BusinessValidationException.class);
    }

    @Test
    void rejectsAPatchOfAnImmutableOrder() {
        Order order = storedOrder();
        order.setStatus(OrderStatus.CANCELLED);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(), json("{\"externalReference\":\"CART-9\"}"), null))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("ORDER_IMMUTABLE"));
    }

    @Test
    void rejectsAPatchAgainstAStaleVersion() {
        Order order = storedOrder();
        order.setVersion(3L);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> patchService.patch(order.getOrderId(), json("{\"externalReference\":\"CART-9\"}"), "\"2\""))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("VERSION_CONFLICT"));
    }

    @Test
    void rederivesTheReturnWindowAfterAPatchOfTheOrderEndDate() {
        Order order = storedOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = patchService.patch(order.getOrderId(),
                json("{\"orderEndDate\":\"2026-12-20\"}"), null);

        assertThat(response.returnStartDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(response.returnEndDate()).isEqualTo(LocalDate.of(2026, 12, 20).plusDays(14));
    }

    private Order storedOrder() {
        Order order = TestFixtures.deliveredOrder();
        order.setReturnStartDate(LocalDate.of(2026, 12, 13));
        order.setReturnEndDate(LocalDate.of(2026, 12, 26));
        order.setFinancialSummary(com.orderplatform.orderservice.domain.model.FinancialSummary
                .of(new java.math.BigDecimal("9998.00"), new java.math.BigDecimal("9998.00")));
        return order;
    }

    private tools.jackson.databind.JsonNode json(String raw) {
        return jsonMapper.readTree(raw);
    }
}
