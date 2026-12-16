package com.orderplatform.orderservice.api.controller;

import java.net.URI;
import java.time.Instant;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.orderplatform.orderservice.api.dto.request.CreateOrderRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.response.CreateOrderResponse;
import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.api.dto.response.PageResponse;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.service.OrderPatchService;
import com.orderplatform.orderservice.service.OrderService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

/**
 * The order resource.
 */
@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders", description = "Create, read, replace and patch orders")
public class OrderController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String IF_MATCH = "If-Match";

    private final OrderService orderService;
    private final OrderPatchService orderPatchService;

    public OrderController(OrderService orderService, OrderPatchService orderPatchService) {
        this.orderService = orderService;
        this.orderPatchService = orderPatchService;
    }

    @PostMapping
    @Operation(summary = "Create an order")
    public ResponseEntity<CreateOrderResponse> create(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        CreateOrderResponse response = orderService.create(request, idempotencyKey);
        URI location = URI.create("/api/v1/orders/" + response.orderId());
        return ResponseEntity.created(location).body(response);
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Read an order")
    public ResponseEntity<OrderResponse> get(@PathVariable String orderId) {
        OrderResponse response = orderService.get(orderId);
        return ResponseEntity.ok()
                .eTag(etag(response.version()))
                .body(response);
    }

    @GetMapping
    @Operation(summary = "Search orders")
    public ResponseEntity<PageResponse<OrderResponse>> search(
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String externalReference,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(orderService.search(customerId, status, from, to, externalReference, pageable));
    }

    @PutMapping("/{orderId}")
    @Operation(summary = "Replace an order")
    public ResponseEntity<OrderResponse> replace(@PathVariable String orderId,
                                                 @Valid @RequestBody ReplaceOrderRequest request,
                                                 @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        OrderResponse response = orderService.replace(orderId, request, ifMatch);
        return ResponseEntity.ok()
                .eTag(etag(response.version()))
                .body(response);
    }

    @PatchMapping(value = "/{orderId}", consumes = {"application/merge-patch+json", "application/json"})
    @Operation(summary = "Patch an order with a JSON Merge Patch document")
    public ResponseEntity<OrderResponse> patch(@PathVariable String orderId,
                                                @RequestBody JsonNode patch,
                                                @RequestHeader(value = IF_MATCH, required = false) String ifMatch) {
        OrderResponse response = orderPatchService.patch(orderId, patch, ifMatch);
        return ResponseEntity.ok()
                .eTag(etag(response.version()))
                .body(response);
    }

    private String etag(Long version) {
        return "\"" + (version == null ? 0 : version) + "\"";
    }
}
