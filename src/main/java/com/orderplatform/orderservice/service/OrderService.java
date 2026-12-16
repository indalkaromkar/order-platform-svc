package com.orderplatform.orderservice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.orderplatform.orderservice.api.dto.request.CreateOrderRequest;
import com.orderplatform.orderservice.api.dto.request.OrderItemRequest;
import com.orderplatform.orderservice.api.dto.request.OrderWriteRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.response.CreateOrderResponse;
import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.api.dto.response.PageResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
import com.orderplatform.orderservice.config.OrderProperties;
import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.domain.policy.OrderStatusTransitions;
import com.orderplatform.orderservice.domain.policy.PriceCalculator;
import com.orderplatform.orderservice.domain.policy.ReturnWindowPolicy;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.exception.OrderNotFoundException;
import com.orderplatform.orderservice.exception.Violation;
import com.orderplatform.orderservice.repository.OrderRepository;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OrderService {

    public static final String ORDER_IMMUTABLE = "ORDER_IMMUTABLE";
    public static final String INVALID_STATUS_TRANSITION = "INVALID_STATUS_TRANSITION";
    public static final String VERSION_CONFLICT = "VERSION_CONFLICT";
    public static final String ORDER_HAS_EXCHANGES = "ORDER_HAS_EXCHANGES";

    private static final int ID_GENERATION_ATTEMPTS = 3;

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final PriceCalculator priceCalculator;
    private final ReturnWindowPolicy returnWindowPolicy;
    private final OrderStatusTransitions statusTransitions;
    private final OrderIdGenerator idGenerator;
    private final IdempotencyService idempotencyService;
    private final OrderMetrics metrics;
    private final OrderProperties orderProperties;
    private final Clock clock;
    private final Validator validator;
    private final JsonMapper jsonMapper;

    public OrderService(OrderRepository orderRepository,
                        OrderMapper orderMapper,
                        PriceCalculator priceCalculator,
                        ReturnWindowPolicy returnWindowPolicy,
                        OrderStatusTransitions statusTransitions,
                        OrderIdGenerator idGenerator,
                        IdempotencyService idempotencyService,
                        OrderMetrics metrics,
                        OrderProperties orderProperties,
                        Clock clock,
                        Validator validator,
                        JsonMapper jsonMapper) {
        this.orderRepository = orderRepository;
        this.orderMapper = orderMapper;
        this.priceCalculator = priceCalculator;
        this.returnWindowPolicy = returnWindowPolicy;
        this.statusTransitions = statusTransitions;
        this.idGenerator = idGenerator;
        this.idempotencyService = idempotencyService;
        this.metrics = metrics;
        this.orderProperties = orderProperties;
        this.clock = clock;
        this.validator = validator;
        this.jsonMapper = jsonMapper;
    }

    // ------------------------------------------------------------------ create

    public CreateOrderResponse create(CreateOrderRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return doCreate(request);
        }

        String hash = idempotencyService.hash(request);
        IdempotencyService.StoredResponse stored = idempotencyService.claim(idempotencyKey, hash);
        if (stored != null) {
            metrics.orderRejected("IDEMPOTENT_REPLAY");
            return jsonMapper.readValue(stored.body(), CreateOrderResponse.class);
        }
        try {
            CreateOrderResponse response = doCreate(request);
            idempotencyService.complete(idempotencyKey, 201, jsonMapper.writeValueAsString(response));
            return response;
        } catch (RuntimeException e) {
            idempotencyService.release(idempotencyKey);
            throw e;
        }
    }

    private CreateOrderResponse doCreate(CreateOrderRequest request) {
        List<Violation> violations = new ArrayList<>(beanViolations(request));
        violations.addAll(crossFieldViolations(request, true));
        if (!violations.isEmpty()) {
            metrics.orderRejected("VALIDATION");
            throw new BusinessValidationException(violations);
        }

        Order order = new Order();
        applyClientFields(order, request);
        order.setStatus(OrderStatus.CREATED);
        order.setReturnsUsed(0);
        order.setReturnCount(request.returnCount() == null ? returnWindowPolicy.defaultReturnCount() : request.returnCount());
        applyReturnWindow(order, request);
        applyTotals(order);

        Order saved = saveWithUniqueId(order);
        metrics.orderCreated();
        return orderMapper.toCreateResponse(saved);
    }

    private Order saveWithUniqueId(Order order) {
        DuplicateKeyException last = null;
        for (int attempt = 0; attempt < ID_GENERATION_ATTEMPTS; attempt++) {
            order.setOrderId(idGenerator.nextOrderId(LocalDate.now(clock)));
            try {
                return orderRepository.save(order);
            } catch (DuplicateKeyException e) {
                last = e;
            }
        }
        throw last;
    }

    // ------------------------------------------------------------------ reads

    public OrderResponse get(String orderId) {
        return orderMapper.toResponse(requireOrder(orderId));
    }

    public Order requireOrder(String orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    public PageResponse<OrderResponse> search(String customerId,
                                              OrderStatus status,
                                              Instant createdFrom,
                                              Instant createdTo,
                                              String externalReference,
                                              Pageable pageable) {
        Page<Order> page = orderRepository.search(customerId, status, createdFrom, createdTo, externalReference, pageable);
        return PageResponse.from(page.map(orderMapper::toResponse));
    }

    // ------------------------------------------------------------------ replace

    public OrderResponse replace(String orderId, ReplaceOrderRequest request, String ifMatch) {
        Order order = requireOrder(orderId);
        guardImmutable(order);
        checkVersion(order, ifMatch);
        return orderMapper.toResponse(applyReplace(order, request));
    }

    /**
     * Validates a full write and applies it to an existing order.
     *
     * @return the saved order
     */
    Order applyReplace(Order order, ReplaceOrderRequest request) {
        List<Violation> violations = new ArrayList<>(beanViolations(request));
        violations.addAll(crossFieldViolations(request, false));
        violations.addAll(exchangeProtectionViolations(order, request));
        if (!violations.isEmpty()) {
            metrics.orderRejected("VALIDATION");
            throw new BusinessValidationException(violations);
        }

        applyClientFields(order, request);
        applyReturnWindow(order, request);
        applyTotals(order);
        applyStatus(order, request.status());

        return save(order);
    }

    // ------------------------------------------------------------------ shared

    void applyClientFields(Order order, OrderWriteRequest request) {
        order.setExternalReference(request.externalReference());
        order.setCurrency(request.currency());
        order.setOrderStartDate(request.orderStartDate());
        order.setOrderEndDate(request.orderEndDate());
        order.setCustomerDetails(orderMapper.toCustomerDetails(request.customerDetails()));
        order.setPaymentDetails(request.paymentDetails() == null
                ? null
                : orderMapper.toPaymentDetails(request.paymentDetails()));
        order.setItems(buildItems(order, request.items()));
    }

    /**
     * Builds the items of an order. Client supplied ids are honoured when they are unique, missing
     * ids are assigned by the server. On a replace, the server managed state of an existing item is
     * carried over.
     */
    private List<OrderItem> buildItems(Order order, List<OrderItemRequest> itemRequests) {
        Map<String, OrderItem> existingById = order.getItems() == null
                ? Map.of()
                : order.getItems().stream().collect(Collectors.toMap(OrderItem::getItemId, Function.identity(),
                        (first, second) -> first));

        List<OrderItem> items = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        int counter = 1;

        for (OrderItemRequest itemRequest : itemRequests) {
            OrderItem item = orderMapper.toOrderItem(itemRequest);
            String itemId = itemRequest.itemId();

            OrderItem existing = itemId == null ? null : existingById.get(itemId);
            if (existing != null) {
                item = item.withItemId(itemId)
                        .withSource(existing.getSource())
                        .withExchangedQuantity(existing.getExchangedQuantity());
            } else {
                itemId = nextFreeItemId(usedIds, counter);
                counter++;
                item = item.withItemId(itemId)
                        .withSource(ItemSource.ORDER)
                        .withExchangedQuantity(0);
            }
            usedIds.add(item.getItemId());
            items.add(item);
        }
        return items;
    }

    private String nextFreeItemId(Set<String> usedIds, int counter) {
        String candidate = "ITM-" + counter;
        while (usedIds.contains(candidate)) {
            candidate = "ITM-" + (++counter);
        }
        return candidate;
    }

    void applyReturnWindow(Order order, OrderWriteRequest request) {
        LocalDate returnStart = returnWindowPolicy.returnStartDate(order.getOrderEndDate());
        order.setReturnStartDate(returnStart);
        order.setReturnEndDate(request.returnEndDate() != null
                ? request.returnEndDate()
                : returnWindowPolicy.defaultReturnEndDate(order.getOrderEndDate()));
    }

    void applyTotals(Order order) {
        BigDecimal total = priceCalculator.orderTotal(order.getItems());
        BigDecimal paid = BigDecimal.ZERO.setScale(PriceCalculator.SCALE);
        if (order.getPaymentDetails() != null && order.getPaymentDetails().getAmount() != null) {
            paid = priceCalculator.scale(order.getPaymentDetails().getAmount());
        }
        order.setTotalAmount(total);
        order.setFinancialSummary(FinancialSummary.of(total, paid));
    }

    void applyStatus(Order order, OrderStatus requestedStatus) {
        if (requestedStatus == null || requestedStatus == order.getStatus()) {
            return;
        }
        if (statusTransitions.isImmutable(order.getStatus())) {
            throw new ConflictException(ORDER_IMMUTABLE,
                    "Order '" + order.getOrderId() + "' is " + order.getStatus() + " and can no longer be changed");
        }
        if (!statusTransitions.isAllowed(order.getStatus(), requestedStatus)) {
            throw new ConflictException(INVALID_STATUS_TRANSITION,
                    "Order '" + order.getOrderId() + "' cannot move from " + order.getStatus() + " to " + requestedStatus);
        }
        order.setStatus(requestedStatus);
        if (requestedStatus == OrderStatus.DELIVERED) {
            order.setDeliveredAt(Instant.now(clock));
        }
    }

    void guardImmutable(Order order) {
        if (statusTransitions.isImmutable(order.getStatus())) {
            throw new ConflictException(ORDER_IMMUTABLE,
                    "Order '" + order.getOrderId() + "' is " + order.getStatus() + " and can no longer be changed");
        }
    }

    void checkVersion(Order order, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return;
        }
        String expected = ifMatch.trim();
        if (expected.startsWith("W/")) {
            expected = expected.substring(2);
        }
        expected = expected.replace("\"", "").trim();
        Long current = order.getVersion();
        if (current == null || !String.valueOf(current).equals(expected)) {
            throw new ConflictException(VERSION_CONFLICT,
                    "Order '" + order.getOrderId() + "' has version " + current + " but If-Match requested " + expected);
        }
    }

    Order save(Order order) {
        try {
            return orderRepository.save(order);
        } catch (OptimisticLockingFailureException e) {
            throw new ConflictException(VERSION_CONFLICT,
                    "Order '" + order.getOrderId() + "' was modified concurrently; retry with the current version");
        }
    }

    // ------------------------------------------------------------------ validation

    List<Violation> beanViolations(Object request) {
        Set<ConstraintViolation<Object>> constraintViolations = validator.validate(request);
        List<Violation> violations = new ArrayList<>();
        for (ConstraintViolation<Object> violation : constraintViolations) {
            violations.add(new Violation(
                    violation.getPropertyPath().toString(),
                    codeOf(violation),
                    violation.getMessage()));
        }
        return violations;
    }

    private String codeOf(ConstraintViolation<Object> violation) {
        String annotation = violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        return annotation.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Rules that span more than one field.
     *
     * @param enforceStartDateNotInPast {@code true} for a create, {@code false} for a replace of an
     *                                  order whose start date is already in the past
     */
    List<Violation> crossFieldViolations(OrderWriteRequest request, boolean enforceStartDateNotInPast) {
        List<Violation> violations = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);

        if (request.orderStartDate() != null && request.orderEndDate() != null
                && request.orderStartDate().isAfter(request.orderEndDate())) {
            violations.add(new Violation("orderStartDate", "ORDER_DATE_RANGE_INVALID",
                    "orderStartDate must not be after orderEndDate"));
        }
        if (enforceStartDateNotInPast && request.orderStartDate() != null
                && request.orderStartDate().isBefore(today)) {
            violations.add(new Violation("orderStartDate", "ORDER_START_DATE_IN_PAST",
                    "orderStartDate must not be earlier than today (" + today + ")"));
        }
        if (request.returnCount() != null && request.returnCount() < 0) {
            violations.add(new Violation("returnCount", "RETURN_COUNT_INVALID",
                    "returnCount must not be negative"));
        }

        LocalDate derivedStart = request.orderEndDate() == null
                ? null
                : returnWindowPolicy.returnStartDate(request.orderEndDate());
        if (request.returnStartDate() != null && derivedStart != null
                && !request.returnStartDate().equals(derivedStart)) {
            violations.add(new Violation("returnStartDate", "RETURN_START_DATE_MISMATCH",
                    "returnStartDate must be " + derivedStart + " (orderEndDate + 1 day)"));
        }
        LocalDate effectiveReturnEnd = request.returnEndDate() != null
                ? request.returnEndDate()
                : (request.orderEndDate() == null ? null : returnWindowPolicy.defaultReturnEndDate(request.orderEndDate()));
        if (effectiveReturnEnd != null && derivedStart != null && effectiveReturnEnd.isBefore(derivedStart)) {
            violations.add(new Violation("returnEndDate", "RETURN_END_DATE_INVALID",
                    "returnEndDate must not be before returnStartDate (" + derivedStart + ")"));
        }

        violations.addAll(paymentViolations(request));
        violations.addAll(itemIdViolations(request));
        return violations;
    }

    private List<Violation> paymentViolations(OrderWriteRequest request) {
        List<Violation> violations = new ArrayList<>();
        if (request.paymentDetails() == null) {
            return violations;
        }
        BigDecimal total = priceCalculator.orderTotal(
                request.items().stream().map(orderMapper::toOrderItem).toList());

        if (request.paymentDetails().amount() != null
                && orderProperties.payment().strictAmountMatch()
                && request.paymentDetails().amount().compareTo(total) != 0) {
            violations.add(new Violation("paymentDetails.amount", "PAYMENT_AMOUNT_MISMATCH",
                    "paymentDetails.amount must equal the computed order total of " + total));
        }
        if (request.paymentDetails().currency() != null
                && !request.paymentDetails().currency().equals(request.currency())) {
            violations.add(new Violation("paymentDetails.currency", "PAYMENT_CURRENCY_MISMATCH",
                    "paymentDetails.currency must equal the order currency " + request.currency()));
        }
        return violations;
    }

    private List<Violation> itemIdViolations(OrderWriteRequest request) {
        List<Violation> violations = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int index = 0;
        for (OrderItemRequest item : request.items()) {
            String itemId = item.itemId();
            if (itemId != null && !itemId.isBlank() && !seen.add(itemId)) {
                violations.add(new Violation("items[" + index + "].itemId", "ITEM_ID_DUPLICATE",
                        "itemId '" + itemId + "' is used more than once"));
            }
            index++;
        }
        return violations;
    }

    /**
     * Items that are referenced by an exchange may neither disappear nor shrink below the quantity
     * that has already been exchanged.
     */
    List<Violation> exchangeProtectionViolations(Order order, ReplaceOrderRequest request) {
        List<Violation> violations = new ArrayList<>();
        Map<String, Integer> minimumQuantities = exchangeGuards(order);
        if (minimumQuantities.isEmpty()) {
            return violations;
        }

        Map<String, OrderItem> submitted = new java.util.HashMap<>();
        for (OrderItemRequest itemRequest : request.items()) {
            if (itemRequest.itemId() != null) {
                submitted.put(itemRequest.itemId(), orderMapper.toOrderItem(itemRequest));
            }
        }

        for (Map.Entry<String, Integer> guard : minimumQuantities.entrySet()) {
            OrderItem item = submitted.get(guard.getKey());
            if (item == null) {
                violations.add(new Violation("items", ORDER_HAS_EXCHANGES,
                        "Item '" + guard.getKey() + "' is referenced by an exchange and cannot be removed"));
            } else if (item.getQuantity() < guard.getValue()) {
                violations.add(new Violation("items", ORDER_HAS_EXCHANGES,
                        "Quantity of item '" + guard.getKey() + "' cannot be lowered below " + guard.getValue()));
            }
        }
        return violations;
    }

    /** Maps the item id of every exchange relevant item to the minimum quantity it must keep. */
    Map<String, Integer> exchangeGuards(Order order) {
        Map<String, Integer> guards = new java.util.HashMap<>();
        if (order.getExchanges() != null) {
            for (Exchange exchange : order.getExchanges()) {
                if (exchange.getOriginalItemId() != null) {
                    guards.merge(exchange.getOriginalItemId(), 0, Math::max);
                }
                if (exchange.getNewItem() != null && exchange.getNewItem().getItemId() != null) {
                    guards.put(exchange.getNewItem().getItemId(), 0);
                }
            }
        }
        if (order.getItems() != null) {
            for (OrderItem item : order.getItems()) {
                if (item.getExchangedQuantity() > 0) {
                    guards.merge(item.getItemId(), item.getExchangedQuantity(), Math::max);
                }
            }
        }
        return guards;
    }
}
