package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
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
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.orderplatform.orderservice.api.dto.response.ExchangeResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapperImpl;
import com.orderplatform.orderservice.client.InventoryClient;
import com.orderplatform.orderservice.config.OrderExchangeProperties;
import com.orderplatform.orderservice.config.OrderProperties;
import com.orderplatform.orderservice.domain.model.BalanceDirection;
import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.ExchangeStatus;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.domain.policy.ExchangeEligibilityPolicy;
import com.orderplatform.orderservice.domain.policy.PriceCalculator;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.exception.OrderNotFoundException;
import com.orderplatform.orderservice.repository.OrderRepository;
import com.orderplatform.orderservice.support.TestFixtures;

import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class ExchangeServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = Instant.parse("2026-12-15T00:00:00Z");

    /** The price difference of the fixture exchange: the new item costs 340.00 more. */
    private static final BigDecimal PRICE_DIFFERENCE = new BigDecimal("340.00");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private InventoryClient inventoryClient;

    @Mock
    private OrderMetrics metrics;

    @Mock
    private IdempotencyService idempotencyService;

    private ExchangeService exchangeService;

    @BeforeEach
    void setUp() {
        exchangeService = new ExchangeService(
                orderRepository,
                new OrderMapperImpl(),
                new ExchangeEligibilityPolicy(new OrderExchangeProperties(false, Set.of("size", "color", "fit"))),
                new PriceCalculator(),
                inventoryClient,
                new OrderIdGenerator(new OrderProperties("Asia/Kolkata", new OrderProperties.Id("ORD"),
                        new OrderProperties.Payment(true))),
                metrics,
                new OrderExchangeProperties(false, Set.of("size", "color", "fit")),
                idempotencyService,
                JsonMapper.builder().build(),
                Clock.fixed(NOW, ZONE));
    }

    @Test
    void exchangesAnItemAndStoresTheExchange() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(true);
        when(orderRepository.applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any()))
                .thenReturn(appliedOrder(order));

        ExchangeResponse response = exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("500.00"))), false, null);

        assertThat(response.status()).isEqualTo(ExchangeStatus.CONFIRMED);
        assertThat(response.orderId()).isEqualTo(order.getOrderId());
        assertThat(response.exchangeId()).startsWith("EXC-20261215-");
        assertThat(response.originalItemValue()).isEqualByComparingTo("4999.00");
        assertThat(response.newItemValue()).isEqualByComparingTo("5339.00");
        assertThat(response.priceDifference()).isEqualByComparingTo(PRICE_DIFFERENCE);
        assertThat(response.amountPaid()).isEqualByComparingTo("500.00");
        assertThat(response.balance().getDirection()).isEqualTo(BalanceDirection.REFUND_TO_CUSTOMER);
        assertThat(response.balance().getAmount()).isEqualByComparingTo("160.00");
        assertThat(response.returnsUsed()).isEqualTo(1);
        assertThat(response.returnsRemaining()).isEqualTo(1);

        ArgumentCaptor<List<OrderItem>> items = ArgumentCaptor.forClass(List.class);
        verify(orderRepository).applyExchange(eq(order.getOrderId()), eq(0L), eq(2), any(), items.capture(), any(), any());
        assertThat(items.getValue()).hasSize(2);
        assertThat(items.getValue().get(0).getExchangedQuantity()).isEqualTo(1);
        assertThat(items.getValue().get(1).getSource()).isEqualTo(ItemSource.EXCHANGE);
        assertThat(items.getValue().get(1).isExchangeable()).isFalse();
    }

    @Test
    void previewsAnExchangeWithoutPersistingIt() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(true);

        ExchangeResponse response = exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("500.00"))), true, null);

        assertThat(response.status()).isEqualTo(ExchangeStatus.PREVIEW);
        assertThat(response.returnsUsed()).isZero();
        verify(orderRepository, never()).applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void rejectsAnExchangeThatIsNotPaidFor() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("10.00"))), false, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> {
                    BusinessValidationException business = (BusinessValidationException) exception;
                    assertThat(business.getViolations()).extracting(violation -> violation.code())
                            .contains("EXCHANGE_PAYMENT_INSUFFICIENT");
                    assertThat(business.getDetails()).containsKeys("outstandingAmount", "priceDifference");
                });
        verify(orderRepository, never()).applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void rejectsAnExchangeWithoutAnyPaymentWhenTheCustomerOwesMoney() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(), TestFixtures.exchangeRequest(), false, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("EXCHANGE_PAYMENT_INSUFFICIENT"));
    }

    @Test
    void acceptsAnExchangeThatIsPaidExactly() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(true);
        when(orderRepository.applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any()))
                .thenReturn(appliedOrder(order));

        ExchangeResponse response = exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(PRICE_DIFFERENCE)), false, null);

        assertThat(response.balance().getDirection()).isEqualTo(BalanceDirection.NONE);
        assertThat(response.balance().getAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsAnExchangeOfAnOrderThatIsNotDelivered() {
        Order order = deliveredOrder();
        order.setStatus(OrderStatus.SHIPPED);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(), TestFixtures.exchangeRequest(), false, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("ORDER_NOT_DELIVERED"));
    }

    @Test
    void rejectsAnExchangeOfAnItemThatIsNotAvailable() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(false);

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("500.00"))), false, null))
                .isInstanceOf(BusinessValidationException.class)
                .satisfies(exception -> assertThat(((BusinessValidationException) exception).getViolations())
                        .extracting(violation -> violation.code())
                        .contains("INVENTORY_UNAVAILABLE"));
        verify(orderRepository, never()).applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void rejectsAnExchangeOfAnUnknownOrder() {
        when(orderRepository.findById("ORD-9")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> exchangeService.exchange("ORD-9", TestFixtures.exchangeRequest(), false, null))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void reportsTheExchangeLimitWhenTheGuardedUpdateDoesNotMatch() {
        Order order = deliveredOrder();
        Order exhausted = deliveredOrder();
        exhausted.setReturnsUsed(2);
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order), Optional.of(exhausted));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(true);
        when(orderRepository.applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any()))
                .thenReturn(null);

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("500.00"))), false, null))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("EXCHANGE_LIMIT_REACHED"));
    }

    @Test
    void reportsAVersionConflictWhenTheOrderChangedInTheMeantime() {
        Order order = deliveredOrder();
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));
        when(inventoryClient.isAvailable(anyString(), anyInt())).thenReturn(true);
        when(orderRepository.applyExchange(anyString(), anyLong(), anyInt(), any(), any(), any(), any()))
                .thenReturn(null);

        assertThatThrownBy(() -> exchangeService.exchange(order.getOrderId(),
                TestFixtures.exchangeRequest(TestFixtures.payment(new BigDecimal("500.00"))), false, null))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("VERSION_CONFLICT"));
    }

    @Test
    void replaysAStoredExchangeForAnIdempotencyKey() {
        ExchangeResponse stored = new ExchangeResponse("EXC-1", "ORD-1", ExchangeStatus.CONFIRMED,
                new BigDecimal("4999.00"), new BigDecimal("5339.00"), new BigDecimal("340.00"),
                new BigDecimal("500.00"), null, 1, 0);
        when(idempotencyService.hash(any())).thenReturn("hash");
        when(idempotencyService.claim("key-1", "hash")).thenReturn(
                new IdempotencyService.StoredResponse(201,
                        JsonMapper.builder().build().writeValueAsString(stored)));

        ExchangeResponse response = exchangeService.exchange("ORD-1",
                TestFixtures.exchangeRequest(), false, "key-1");

        assertThat(response.exchangeId()).isEqualTo("EXC-1");
        verify(orderRepository, never()).findById(anyString());
    }

    @Test
    void listsTheExchangesOfAnOrder() {
        Order order = deliveredOrder();
        order.setExchanges(List.of(Exchange.builder().exchangeId("EXC-1").originalItemId("ITM-1").build()));
        when(orderRepository.findById(order.getOrderId())).thenReturn(Optional.of(order));

        assertThat(exchangeService.exchangesOf(order.getOrderId())).singleElement()
                .satisfies(exchange -> assertThat(exchange.getExchangeId()).isEqualTo("EXC-1"));
    }

    private Order deliveredOrder() {
        Order order = TestFixtures.deliveredOrder();
        order.setReturnStartDate(LocalDate.of(2026, 12, 10));
        order.setReturnEndDate(LocalDate.of(2026, 12, 20));
        return order;
    }

    private Order appliedOrder(Order order) {
        Order updated = deliveredOrder();
        updated.setReturnsUsed(1);
        updated.setVersion(1L);
        return updated;
    }
}
