package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.orderplatform.orderservice.api.dto.request.CreateOrderRequest;
import com.orderplatform.orderservice.api.dto.request.OrderItemRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.response.CreateOrderResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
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
import com.orderplatform.orderservice.exception.OrderNotFoundException;
import com.orderplatform.orderservice.repository.OrderRepository;
import com.orderplatform.orderservice.support.TestFixtures;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private OrderMetrics metrics;

    private OrderService orderService;
    private ValidatorFactory validatorFactory;

    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        OrderMapper mapper = new OrderMapperImpl();
        orderService = new OrderService(
                orderRepository,
                mapper,
                new PriceCalculator(),
                new ReturnWindowPolicy(new OrderReturnProperties(14, 1)),
                new OrderStatusTransitions(),
                new OrderIdGenerator(new OrderProperties("Asia/Kolkata", new OrderProperties.Id("ORD"),
                        new OrderProperties.Payment(true))),
                idempotencyService,
                metrics,
                new OrderProperties("Asia/Kolkata", new OrderProperties.Id("ORD"),
                        new OrderProperties.Payment(true)),
                Clock.fixed(NOW, ZONE),
                validatorFactory.getValidator(),
                JsonMapper.builder().build());
    }

    @Test
    void createsAnOrderWithDerivedFields() {
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateOrderResponse response = orderService.create(TestFixtures.createRequest(), null);

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(captor.capture());
        Order saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(saved.getReturnStartDate()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(saved.getReturnEndDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(saved.getReturnsUsed()).isZero();
        assertThat(saved.getReturnCount()).isEqualTo(1);
        assertThat(saved.getTotalAmount()).isEqualByComparingTo("4999.00");
        assertThat(saved.getOrderId()).startsWith("ORD-20261205-");
        assertThat(saved.getItems()).singleElement().satisfies(item -> assertThat(item.getItemId()).isEqualTo("ITM-1"));
        assertThat(response.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(response.totalAmount()).isEqualByComparingTo("4999.00");
    }

    @Test
    void ignoresAClientSuppliedReturnStartDateThatDoesNotMatch() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, LocalDate.of(2026, 12, 20), null, 1, null, TestFixtures.customer(),
                TestFixtures.payment(), List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("RETURN_START_DATE_MISMATCH"));
    }

    @Test
    void rejectsAnOrderThatStartsBeforeToday() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", LocalDate.of(2026, 12, 1),
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_START_DATE_IN_PAST"));
    }

    @Test
    void rejectsAnOrderThatEndsBeforeItStarts() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.END_DATE,
                TestFixtures.START_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_DATE_RANGE_INVALID"));
    }

    @Test
    void rejectsAPaymentThatDoesNotMatchTheComputedTotal() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(),
                TestFixtures.payment(new BigDecimal("10.00")), List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("PAYMENT_AMOUNT_MISMATCH"));
    }

    @Test
    void rejectsAPaymentInAnotherCurrency() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(),
                new com.orderplatform.orderservice.api.dto.request.PaymentDetailsRequest(
                        com.orderplatform.orderservice.domain.model.PaymentMethod.CARD,
                        com.orderplatform.orderservice.domain.model.PaymentStatus.CAPTURED,
                        new BigDecimal("4999.00"), "USD", "TXN-1", "tok", "VISA", "4242", null),
                List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("PAYMENT_CURRENCY_MISMATCH"));
    }

    @Test
    void reportsEveryViolationAtOnce() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", LocalDate.of(2026, 12, 20),
                LocalDate.of(2026, 12, 10), null, null, -1, null, TestFixtures.customer(),
                TestFixtures.payment(new BigDecimal("10.00")), List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_DATE_RANGE_INVALID", "RETURN_COUNT_INVALID", "PAYMENT_AMOUNT_MISMATCH"));
    }

    @Test
    void rejectsTwoItemsWithTheSameId() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.itemWithId("ITM-1"), TestFixtures.itemWithId("ITM-1")));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ITEM_ID_DUPLICATE"));
    }

    @Test
    void replaysAStoredResponseForAnIdempotencyKey() {
        CreateOrderResponse stored = new CreateOrderResponse("ORD-1", OrderStatus.CREATED,
                new BigDecimal("4999.00"), "INR", LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 26), NOW);
        when(idempotencyService.hash(any())).thenReturn("hash");
        when(idempotencyService.claim("key-1", "hash"))
                .thenReturn(new IdempotencyService.StoredResponse(201, jsonMapper().writeValueAsString(stored)));

        CreateOrderResponse response = orderService.create(TestFixtures.createRequest(), "key-1");

        assertThat(response.orderId()).isEqualTo("ORD-1");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void storesTheResponseForAnIdempotencyKey() {
        when(idempotencyService.hash(any())).thenReturn("hash");
        when(idempotencyService.claim("key-1", "hash")).thenReturn(null);
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orderService.create(TestFixtures.createRequest(), "key-1");

        verify(idempotencyService).complete(eq("key-1"), eq(201), anyString());
    }

    @Test
    void releasesTheIdempotencyKeyWhenTheCreateFails() {
        when(idempotencyService.hash(any())).thenReturn("hash");
        when(idempotencyService.claim("key-1", "hash")).thenReturn(null);

        assertThatThrownBy(() -> orderService.create(
                new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE, TestFixtures.END_DATE, null, null, 1,
                        null, TestFixtures.customer(), TestFixtures.payment(new BigDecimal("1.00")),
                        List.of(TestFixtures.item())), "key-1"))
                .isInstanceOf(BusinessValidationException.class);

        verify(idempotencyService).release("key-1");
    }

    @Test
    void rejectsAnUnknownOrder() {
        when(orderRepository.findById("ORD-9")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.get("ORD-9")).isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void replacesTheClientWritableFieldsAndKeepsTheServerManagedOnes() {
        Order order = TestFixtures.deliveredOrder();
        order.setStatus(OrderStatus.CONFIRMED);
        order.setCreatedAt(NOW);
        order.setCreatedBy("checkout-service");
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ReplaceOrderRequest request = TestFixtures.replaceRequest();
        orderService.replace(order.getOrderId(), request, null);

        assertThat(order.getOrderId()).isEqualTo("ORD-20261206-ABCDEFGHJKM");
        assertThat(order.getCreatedAt()).isEqualTo(NOW);
        assertThat(order.getCreatedBy()).isEqualTo("checkout-service");
        assertThat(order.getReturnStartDate()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(order.getTotalAmount()).isEqualByComparingTo("4999.00");
    }

    @Test
    void rejectsAChangeOfAnImmutableOrder() {
        Order order = TestFixtures.deliveredOrder();
        order.setStatus(OrderStatus.CANCELLED);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.replace(order.getOrderId(), TestFixtures.replaceRequest(), null))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("ORDER_IMMUTABLE"));
    }

    @Test
    void rejectsAnIllegalStatusTransition() {
        Order order = TestFixtures.deliveredOrder();
        order.setStatus(OrderStatus.CREATED);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        ReplaceOrderRequest request = new ReplaceOrderRequest("CART-88231", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, OrderStatus.DELIVERED, TestFixtures.customer(),
                TestFixtures.payment(), List.of(TestFixtures.itemWithId("ITM-1")));

        assertThatThrownBy(() -> orderService.replace(order.getOrderId(), request, null))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("INVALID_STATUS_TRANSITION"));
    }

    @Test
    void setsTheDeliveryTimestampWhenAnOrderIsDelivered() {
        Order order = TestFixtures.deliveredOrder();
        order.setStatus(OrderStatus.SHIPPED);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ReplaceOrderRequest request = new ReplaceOrderRequest("CART-88231", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, OrderStatus.DELIVERED, TestFixtures.customer(),
                TestFixtures.payment(), List.of(TestFixtures.itemWithId("ITM-1")));
        orderService.replace(order.getOrderId(), request, null);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveredAt()).isEqualTo(NOW);
    }

    @Test
    void rejectsAStaleVersion() {
        Order order = TestFixtures.deliveredOrder();
        order.setVersion(3L);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.replace(order.getOrderId(), TestFixtures.replaceRequest(), "\"2\""))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("VERSION_CONFLICT"));
    }

    @Test
    void acceptsAWeakAndAQuotedVersion() {
        Order order = TestFixtures.deliveredOrder();
        order.setVersion(3L);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orderService.replace(order.getOrderId(), TestFixtures.replaceRequest(), "W/\"3\"");

        verify(orderRepository).save(order);
    }

    @Test
    void rejectsTheRemovalOfAnItemThatIsReferencedByAnExchange() {
        Order order = TestFixtures.deliveredOrder();
        order.getItems().get(0).setExchangedQuantity(1);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        ReplaceOrderRequest request = new ReplaceOrderRequest("CART-88231", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.itemWithId("ITM-2")));

        assertThatThrownBy(() -> orderService.replace(order.getOrderId(), request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_HAS_EXCHANGES"));
    }

    @Test
    void rejectsALowerQuantityOfAnItemThatIsReferencedByAnExchange() {
        Order order = TestFixtures.deliveredOrder();
        order.getItems().get(0).setExchangedQuantity(2);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        ReplaceOrderRequest request = new ReplaceOrderRequest("CART-88231", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.itemWithId("ITM-1")));

        assertThatThrownBy(() -> orderService.replace(order.getOrderId(), request, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_HAS_EXCHANGES"));
    }

    @Test
    void assignsAFreeItemIdWhenTheClientDoesNotSupplyOne() {
        Order order = TestFixtures.deliveredOrder();
        order.setItems(List.of(TestFixtures.deliveredOrder().getItems().get(0)));
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ReplaceOrderRequest request = new ReplaceOrderRequest("CART-88231", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(), TestFixtures.payment(),
                List.of(TestFixtures.item()));
        orderService.replace(order.getOrderId(), request, null);

        assertThat(order.getItems()).singleElement()
                .satisfies(item -> assertThat(item.getItemId()).isEqualTo("ITM-1"));
    }

    @Test
    void countsTheRejectedOrders() {
        CreateOrderRequest request = new CreateOrderRequest("CART-1", "INR", TestFixtures.START_DATE,
                TestFixtures.END_DATE, null, null, 1, null, TestFixtures.customer(),
                TestFixtures.payment(new BigDecimal("10.00")), List.of(TestFixtures.item()));

        assertThatThrownBy(() -> orderService.create(request, null))
                .isInstanceOf(BusinessValidationException.class);

        verify(metrics).orderRejected("VALIDATION");
    }

    private JsonMapper jsonMapper() {
        return JsonMapper.builder().build();
    }
}
