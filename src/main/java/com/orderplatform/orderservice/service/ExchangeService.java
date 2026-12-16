package com.orderplatform.orderservice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.orderplatform.orderservice.api.dto.request.ExchangeRequest;
import com.orderplatform.orderservice.api.dto.response.ExchangeResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
import com.orderplatform.orderservice.client.InventoryClient;
import com.orderplatform.orderservice.config.OrderExchangeProperties;
import com.orderplatform.orderservice.domain.model.Balance;
import com.orderplatform.orderservice.domain.model.BalanceDirection;
import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.ExchangeStatus;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.policy.ExchangeEligibilityPolicy;
import com.orderplatform.orderservice.domain.policy.PriceCalculator;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.exception.OrderNotFoundException;
import com.orderplatform.orderservice.exception.Violation;
import com.orderplatform.orderservice.repository.OrderRepository;

import tools.jackson.databind.json.JsonMapper;

/**
 * Exchanges a delivered item for a similar one.
 *
 * <p>An exchange is one atomic update of the order document. The update is guarded by the version
 * and by the number of remaining returns, so two concurrent exchanges can never both pass the
 * limit. Nothing is written when an exchange is rejected.
 */
@Service
public class ExchangeService {

    public static final String EXCHANGE_LIMIT_REACHED = "EXCHANGE_LIMIT_REACHED";
    public static final String VERSION_CONFLICT = "VERSION_CONFLICT";
    public static final String INVENTORY_UNAVAILABLE = "INVENTORY_UNAVAILABLE";
    public static final String EXCHANGE_PAYMENT_INSUFFICIENT = "EXCHANGE_PAYMENT_INSUFFICIENT";
    public static final String EXCHANGE_PAYMENT_CURRENCY_MISMATCH = "EXCHANGE_PAYMENT_CURRENCY_MISMATCH";
    public static final String EXCHANGE_PAYMENT_INVALID = "EXCHANGE_PAYMENT_INVALID";
    public static final String EXCHANGE_PAYMENT_REFERENCE_MISSING = "EXCHANGE_PAYMENT_REFERENCE_MISSING";
    public static final String IDEMPOTENT_REPLAY = "IDEMPOTENT_REPLAY";

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(PriceCalculator.SCALE);

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final ExchangeEligibilityPolicy eligibilityPolicy;
    private final PriceCalculator priceCalculator;
    private final InventoryClient inventoryClient;
    private final OrderIdGenerator idGenerator;
    private final OrderMetrics metrics;
    private final OrderExchangeProperties exchangeProperties;
    private final IdempotencyService idempotencyService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public ExchangeService(OrderRepository orderRepository,
                           OrderMapper orderMapper,
                           ExchangeEligibilityPolicy eligibilityPolicy,
                           PriceCalculator priceCalculator,
                           InventoryClient inventoryClient,
                           OrderIdGenerator idGenerator,
                           OrderMetrics metrics,
                           OrderExchangeProperties exchangeProperties,
                           IdempotencyService idempotencyService,
                           JsonMapper jsonMapper,
                           Clock clock) {
        this.orderRepository = orderRepository;
        this.orderMapper = orderMapper;
        this.eligibilityPolicy = eligibilityPolicy;
        this.priceCalculator = priceCalculator;
        this.inventoryClient = inventoryClient;
        this.idGenerator = idGenerator;
        this.metrics = metrics;
        this.exchangeProperties = exchangeProperties;
        this.idempotencyService = idempotencyService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * Runs an exchange, optionally idempotent.
     *
     * @param dryRun        when {@code true} the exchange is only evaluated and returned as a preview
     * @param idempotencyKey the key that makes a retry return the original response
     */
    public ExchangeResponse exchange(String orderId, ExchangeRequest request, boolean dryRun, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return doExchange(orderId, request, dryRun);
        }

        String hash = idempotencyService.hash(request);
        IdempotencyService.StoredResponse stored = idempotencyService.claim(idempotencyKey, hash);
        if (stored != null) {
            metrics.orderRejected(IDEMPOTENT_REPLAY);
            return jsonMapper.readValue(stored.body(), ExchangeResponse.class);
        }
        try {
            ExchangeResponse response = doExchange(orderId, request, dryRun);
            idempotencyService.complete(idempotencyKey, dryRun ? 200 : 201,
                    jsonMapper.writeValueAsString(response));
            return response;
        } catch (RuntimeException e) {
            idempotencyService.release(idempotencyKey);
            throw e;
        }
    }

    private ExchangeResponse doExchange(String orderId, ExchangeRequest request, boolean dryRun) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));

        OrderItem original = findItem(order, request.originalItemId());
        OrderItem newItem = orderMapper.toOrderItem(request.newItem())
                .withSource(ItemSource.EXCHANGE)
                .withExchangedQuantity(0)
                .withExchangeable(exchangeProperties.allowReExchange());
        String newItemCurrency = request.currency() == null ? order.getCurrency() : request.currency();

        List<Violation> violations = new ArrayList<>();
        Map<String, Object> details = new LinkedHashMap<>();
        violations.addAll(eligibilityViolations(order, request, newItem, newItemCurrency));
        if (violations.isEmpty()) {
            PaymentCheck payment = paymentCheck(order, request, original, newItem);
            violations.addAll(payment.violations());
            details.putAll(payment.details());
        }
        if (violations.isEmpty() && !inventoryClient.isAvailable(newItem.getSku(), request.quantity())) {
            violations.add(new Violation("newItem.sku", INVENTORY_UNAVAILABLE,
                    "Sku '" + newItem.getSku() + "' is not available in the requested quantity"));
        }
        if (!violations.isEmpty()) {
            metrics.orderRejected("EXCHANGE");
            throw new BusinessValidationException(violations, details);
        }

        Exchange exchange = buildExchange(order, request, original, newItem);
        List<OrderItem> items = itemsAfterExchange(order, original, newItem, request.quantity());
        FinancialSummary summary = summaryAfterExchange(order, exchange, items);

        if (dryRun) {
            exchange.setStatus(ExchangeStatus.PREVIEW);
            return toResponse(exchange, order, order.getReturnsUsed());
        }

        Order updated = orderRepository.applyExchange(orderId,
                order.getVersion(),
                order.getReturnCount(),
                appendExchange(order, exchange),
                items,
                summary,
                Instant.now(clock));
        if (updated == null) {
            throw concurrencyConflict(orderId);
        }
        metrics.orderExchanged();
        return toResponse(exchange, updated, updated.getReturnsUsed());
    }

    /** The exchanges already recorded on an order. */
    public List<Exchange> exchangesOf(String orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
        return order.getExchanges() == null ? List.of() : List.copyOf(order.getExchanges());
    }

    private List<Violation> eligibilityViolations(Order order,
                                                   ExchangeRequest request,
                                                   OrderItem newItem,
                                                   String newItemCurrency) {
        ExchangeEligibilityPolicy.Result result = eligibilityPolicy.evaluate(
                order,
                request.originalItemId(),
                request.quantity(),
                newItem,
                newItemCurrency,
                LocalDate.now(clock));
        return result.violations().stream()
                .map(violation -> new Violation(violation.field(), violation.code(), violation.message()))
                .toList();
    }

    /** The result of the payment check: the violations and the amounts behind them. */
    private record PaymentCheck(List<Violation> violations, Map<String, Object> details) {
    }

    /**
     * The customer has to pay the price difference of an upgrade. An exchange that costs less
     * results in a refund instead.
     */
    private PaymentCheck paymentCheck(Order order, ExchangeRequest request, OrderItem original, OrderItem newItem) {
        List<Violation> violations = new ArrayList<>();
        Map<String, Object> details = new LinkedHashMap<>();

        if (request.paymentDetails() != null) {
            violations.addAll(paymentDetailsViolations(order, request));
        }

        Financials financials = financials(order, request, original, newItem);
        if (financials.balance().getDirection() == BalanceDirection.PAYABLE_BY_CUSTOMER) {
            violations.add(new Violation("paymentDetails.amount", EXCHANGE_PAYMENT_INSUFFICIENT,
                    "The payment is lower than the price difference of " + financials.priceDifference()));
            details.put("outstandingAmount", financials.balance().getAmount());
            details.put("priceDifference", financials.priceDifference());
        }
        return new PaymentCheck(violations, details);
    }

    private List<Violation> paymentDetailsViolations(Order order, ExchangeRequest request) {
        List<Violation> violations = new ArrayList<>();
        var payment = request.paymentDetails();

        if (payment.method() == null) {
            violations.add(new Violation("paymentDetails.method", EXCHANGE_PAYMENT_INVALID,
                    "paymentDetails.method is required"));
        }
        if (payment.currency() != null && !payment.currency().equals(order.getCurrency())) {
            violations.add(new Violation("paymentDetails.currency", EXCHANGE_PAYMENT_CURRENCY_MISMATCH,
                    "paymentDetails.currency must equal the order currency " + order.getCurrency()));
        }
        if (payment.amount() == null || payment.amount().signum() <= 0) {
            violations.add(new Violation("paymentDetails.amount", EXCHANGE_PAYMENT_INVALID,
                    "paymentDetails.amount must be greater than zero"));
        }
        boolean hasReference = (payment.transactionRef() != null && !payment.transactionRef().isBlank())
                || (payment.paymentToken() != null && !payment.paymentToken().isBlank());
        if (!hasReference) {
            violations.add(new Violation("paymentDetails.transactionRef", EXCHANGE_PAYMENT_REFERENCE_MISSING,
                    "paymentDetails needs a transactionRef or a paymentToken"));
        }
        return violations;
    }

    /** The money of an exchange. */
    private record Financials(BigDecimal originalItemValue,
                              BigDecimal newItemValue,
                              BigDecimal priceDifference,
                              BigDecimal amountPaid,
                              Balance balance) {
    }

    private Financials financials(Order order, ExchangeRequest request, OrderItem original, OrderItem newItem) {
        BigDecimal originalItemValue = priceCalculator.scale(
                priceCalculator.perUnitNetPrice(original)
                        .multiply(BigDecimal.valueOf(request.quantity())));
        BigDecimal newItemValue = priceCalculator.lineValue(newItem);
        BigDecimal priceDifference = priceCalculator.scale(newItemValue.subtract(originalItemValue));
        BigDecimal amountPaid = request.paymentDetails() == null || request.paymentDetails().amount() == null
                ? ZERO
                : priceCalculator.scale(request.paymentDetails().amount());
        BigDecimal net = priceCalculator.scale(priceDifference.subtract(amountPaid));

        Balance balance;
        if (net.signum() > 0) {
            balance = Balance.builder()
                    .amount(net)
                    .currency(order.getCurrency())
                    .direction(BalanceDirection.PAYABLE_BY_CUSTOMER)
                    .build();
        } else if (net.signum() < 0) {
            balance = Balance.builder()
                    .amount(net.negate())
                    .currency(order.getCurrency())
                    .direction(BalanceDirection.REFUND_TO_CUSTOMER)
                    .build();
        } else {
            balance = Balance.none(order.getCurrency());
        }
        return new Financials(originalItemValue, newItemValue, priceDifference, amountPaid, balance);
    }

    private Exchange buildExchange(Order order, ExchangeRequest request, OrderItem original, OrderItem newItem) {
        Financials financials = financials(order, request, original, newItem);

        return Exchange.builder()
                .exchangeId(idGenerator.nextExchangeId(LocalDate.now(clock)))
                .originalItemId(original.getItemId())
                .originalProductId(original.getProductId())
                .originalSku(original.getSku())
                .originalName(original.getName())
                .originalUnitPrice(original.getUnitPrice())
                .originalDiscount(original.getDiscount())
                .originalTax(original.getTax())
                .quantity(request.quantity())
                .newItem(newItem)
                .reasonCode(request.reasonCode())
                .reasonText(request.reasonText())
                .originalItemValue(financials.originalItemValue())
                .newItemValue(financials.newItemValue())
                .priceDifference(financials.priceDifference())
                .amountPaid(financials.amountPaid())
                .balance(financials.balance())
                .paymentDetails(request.paymentDetails() == null
                        ? null
                        : orderMapper.toPaymentDetails(request.paymentDetails()))
                .createdAt(Instant.now(clock))
                .status(ExchangeStatus.CONFIRMED)
                .build();
    }

    /** The items of the order after the exchange: the original line loses the exchanged units. */
    private List<OrderItem> itemsAfterExchange(Order order, OrderItem original, OrderItem newItem, int exchangedQuantity) {
        List<OrderItem> items = new ArrayList<>();
        boolean replaced = false;
        for (OrderItem item : order.getItems()) {
            if (!replaced && item.getItemId().equals(original.getItemId())) {
                items.add(item.withExchangedQuantity(item.getExchangedQuantity() + exchangedQuantity));
                replaced = true;
            } else {
                items.add(item);
            }
        }
        items.add(newItem.withItemId(nextItemId(order)));
        return items;
    }

    private String nextItemId(Order order) {
        Set<String> used = order.getItems().stream()
                .map(OrderItem::getItemId)
                .collect(Collectors.toSet());
        int counter = 1;
        String candidate = "ITM-" + counter;
        while (used.contains(candidate)) {
            candidate = "ITM-" + (++counter);
        }
        return candidate;
    }

    private List<Exchange> appendExchange(Order order, Exchange exchange) {
        List<Exchange> exchanges = new ArrayList<>();
        if (order.getExchanges() != null) {
            exchanges.addAll(order.getExchanges());
        }
        exchanges.add(exchange);
        return exchanges;
    }

    private FinancialSummary summaryAfterExchange(Order order, Exchange exchange, List<OrderItem> items) {
        BigDecimal orderTotal = priceCalculator.orderTotal(items);
        FinancialSummary current = order.getFinancialSummary();
        BigDecimal amountPaid = current == null || current.getAmountPaid() == null ? ZERO : current.getAmountPaid();
        BigDecimal refundDue = current == null || current.getRefundDue() == null ? ZERO : current.getRefundDue();

        if (exchange.getAmountPaid() != null) {
            amountPaid = amountPaid.add(exchange.getAmountPaid());
        }
        if (exchange.getBalance().getDirection() == BalanceDirection.REFUND_TO_CUSTOMER) {
            refundDue = refundDue.add(exchange.getBalance().getAmount());
        }

        return FinancialSummary.builder()
                .orderTotal(orderTotal)
                .amountPaid(priceCalculator.scale(amountPaid))
                .refundDue(priceCalculator.scale(refundDue))
                .amountOutstanding(priceCalculator.scale(orderTotal.subtract(amountPaid).max(BigDecimal.ZERO)))
                .build();
    }

    private ExchangeResponse toResponse(Exchange exchange, Order order, int returnsUsed) {
        return new ExchangeResponse(
                exchange.getExchangeId(),
                order.getOrderId(),
                exchange.getStatus(),
                exchange.getOriginalItemValue(),
                exchange.getNewItemValue(),
                exchange.getPriceDifference(),
                exchange.getAmountPaid(),
                exchange.getBalance(),
                returnsUsed,
                Math.max(order.getReturnCount() - returnsUsed, 0));
    }

    /**
     * The guarded update did not match. Either the order ran out of returns or it was changed by
     * somebody else in the meantime.
     */
    private ConflictException concurrencyConflict(String orderId) {
        Order current = orderRepository.findById(orderId).orElse(null);
        if (current != null && current.getReturnsUsed() >= current.getReturnCount()) {
            metrics.orderRejected(EXCHANGE_LIMIT_REACHED);
            return new ConflictException(EXCHANGE_LIMIT_REACHED,
                    "All " + current.getReturnCount() + " permitted return/exchange action(s) have been used");
        }
        metrics.orderRejected(VERSION_CONFLICT);
        return new ConflictException(VERSION_CONFLICT,
                "Order '" + orderId + "' was modified concurrently; retry the exchange");
    }

    private OrderItem findItem(Order order, String itemId) {
        if (itemId == null || order.getItems() == null) {
            return null;
        }
        return order.getItems().stream()
                .filter(item -> itemId.equals(item.getItemId()))
                .findFirst()
                .orElse(null);
    }
}
