package com.orderplatform.orderservice.api.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.orderplatform.orderservice.api.dto.request.ExchangeRequest;
import com.orderplatform.orderservice.api.dto.response.ExchangeResponse;
import com.orderplatform.orderservice.api.dto.response.ExchangeSummary;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
import com.orderplatform.orderservice.service.ExchangeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * The exchanges of an order.
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}/exchanges")
@Tag(name = "Exchanges", description = "Request and list exchanges of an order")
public class ExchangeController {

    private final ExchangeService exchangeService;
    private final OrderMapper orderMapper;

    public ExchangeController(ExchangeService exchangeService, OrderMapper orderMapper) {
        this.exchangeService = exchangeService;
        this.orderMapper = orderMapper;
    }

    @PostMapping
    @Operation(summary = "Request an exchange")
    public ResponseEntity<ExchangeResponse> exchange(
            @PathVariable String orderId,
            @Valid @RequestBody ExchangeRequest request,
            @RequestParam(name = "dryRun", defaultValue = "false") boolean dryRun,
            @RequestHeader(value = OrderController.IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        ExchangeResponse response = exchangeService.exchange(orderId, request, dryRun, idempotencyKey);
        return dryRun ? ResponseEntity.ok(response) : ResponseEntity.status(201).body(response);
    }

    @GetMapping
    @Operation(summary = "List the exchanges of an order")
    public ResponseEntity<List<ExchangeSummary>> list(@PathVariable String orderId) {
        List<ExchangeSummary> exchanges = exchangeService.exchangesOf(orderId).stream()
                .map(orderMapper::toExchangeSummary)
                .toList();
        return ResponseEntity.ok(exchanges);
    }
}
