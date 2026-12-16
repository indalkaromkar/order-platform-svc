package com.orderplatform.orderservice.service;

import org.springframework.stereotype.Service;

import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
import com.orderplatform.orderservice.domain.model.Order;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Applies an RFC 7396 JSON Merge Patch to an order.
 *
 * <p>The patch is not applied to the document but to a projection of the order that holds exactly
 * the client writable fields. The merged projection is validated like any other write, so a patch
 * can never bypass a business rule.
 */
@Service
public class OrderPatchService {

    private final OrderService orderService;
    private final JsonMergePatchEngine mergePatchEngine;
    private final OrderMapper orderMapper;
    private final JsonMapper jsonMapper;

    public OrderPatchService(OrderService orderService,
                             JsonMergePatchEngine mergePatchEngine,
                             OrderMapper orderMapper,
                             JsonMapper jsonMapper) {
        this.orderService = orderService;
        this.mergePatchEngine = mergePatchEngine;
        this.orderMapper = orderMapper;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Patches an order.
     *
     * @param patch   the merge patch document
     * @param ifMatch the expected version of the order, may be {@code null}
     */
    public OrderResponse patch(String orderId, JsonNode patch, String ifMatch) {
        Order order = orderService.requireOrder(orderId);
        orderService.guardImmutable(order);
        orderService.checkVersion(order, ifMatch);

        ReplaceOrderRequest request = mergeIntoRequest(order, patch);
        return orderMapper.toResponse(orderService.applyReplace(order, request));
    }

    private ReplaceOrderRequest mergeIntoRequest(Order order, JsonNode patch) {
        ObjectNode projection = jsonMapper.valueToTree(orderMapper.toReplaceRequest(order));
        // The server owns the return window and re-derives it from the order end date. A patch that
        // carries an explicit returnEndDate still wins, because the merge adds it back.
        projection.remove("returnStartDate");
        projection.remove("returnEndDate");

        JsonNode merged = mergePatchEngine.apply(projection, patch);
        return jsonMapper.treeToValue(merged, ReplaceOrderRequest.class);
    }
}
