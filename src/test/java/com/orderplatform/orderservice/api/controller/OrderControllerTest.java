package com.orderplatform.orderservice.api.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.orderplatform.orderservice.api.dto.request.CreateOrderRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.response.CreateOrderResponse;
import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.config.JacksonConfig;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.exception.OrderNotFoundException;
import com.orderplatform.orderservice.exception.Violation;
import com.orderplatform.orderservice.service.OrderPatchService;
import com.orderplatform.orderservice.service.OrderService;

@WebMvcTest(OrderController.class)
@Import(JacksonConfig.class)
class OrderControllerTest {


    private static final String VALID_ORDER = """
            {
              "externalReference": "CART-1",
              "currency": "INR",
              "orderStartDate": "2026-12-06",
              "orderEndDate": "2026-12-12",
              "returnCount": 1,
              "customerDetails": {"customerId": "CUST-1"},
              "items": [{
                "productId": "P-1", "sku": "SKU-1", "name": "T-Shirt", "category": "APPAREL",
                "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00
              }]
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private OrderPatchService orderPatchService;

    @Test
    void createsAnOrderAndAnswersWithALocationHeader() throws Exception {
        when(orderService.create(any(CreateOrderRequest.class), eq("key-1")))
                .thenReturn(new CreateOrderResponse("ORD-1", OrderStatus.CREATED, new BigDecimal("4999.00"),
                        "INR", LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 26), null));

        mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "externalReference": "CART-1",
                                  "currency": "INR",
                                  "orderStartDate": "2026-12-06",
                                  "orderEndDate": "2026-12-12",
                                  "returnCount": 1,
                                  "customerDetails": {"customerId": "CUST-1"},
                                  "items": [{
                                    "productId": "P-1", "sku": "SKU-1", "name": "T-Shirt", "category": "APPAREL",
                                    "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00
                                  }]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/orders/ORD-1"))
                .andExpect(jsonPath("$.orderId").value("ORD-1"))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    void answersAGetWithAnEtag() throws Exception {
        when(orderService.get("ORD-1")).thenReturn(response());

        mockMvc.perform(get("/api/v1/orders/ORD-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"3\""))
                .andExpect(jsonPath("$.orderId").value("ORD-1"));
    }

    @Test
    void answersAnUnknownOrderWithAProblemDocument() throws Exception {
        when(orderService.get("ORD-9")).thenThrow(new OrderNotFoundException("ORD-9"));

        mockMvc.perform(get("/api/v1/orders/ORD-9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.orderId").value("ORD-9"));
    }

    @Test
    void answersAnInvalidBodyWithAllViolations() throws Exception {
        when(orderService.create(any(CreateOrderRequest.class), any()))
                .thenThrow(new BusinessValidationException(List.of(
                        new Violation("currency", "INVALID_CURRENCY", "currency must be an ISO-4217 code"),
                        new Violation("items", "ITEM_ID_DUPLICATE", "itemId 'ITM-1' is used more than once"))));

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_ORDER))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.violations.length()").value(2))
                .andExpect(jsonPath("$.violations[0].code").value("INVALID_CURRENCY"))
                .andExpect(jsonPath("$.violations[1].field").value("items"));
    }

    @Test
    void answersAConflictWithItsCode() throws Exception {
        when(orderService.replace(eq("ORD-1"), any(ReplaceOrderRequest.class), any()))
                .thenThrow(new ConflictException("VERSION_CONFLICT", "version mismatch"));

        mockMvc.perform(put("/api/v1/orders/ORD-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_ORDER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    @Test
    void rejectsAMalformedBody() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void rejectsUnknownPropertiesInTheBody() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\",\"typoField\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void rejectsAnUnsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void passesTheIdempotencyKeyToTheService() throws Exception {
        when(orderService.create(any(CreateOrderRequest.class), eq("key-9")))
                .thenReturn(new CreateOrderResponse("ORD-1", OrderStatus.CREATED, new BigDecimal("4999.00"),
                        "INR", LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 26), null));

        mockMvc.perform(post("/api/v1/orders")
                        .header("Idempotency-Key", "key-9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_ORDER))
                .andExpect(status().isCreated());

        verify(orderService).create(any(CreateOrderRequest.class), eq("key-9"));
    }

    @Test
    void patchesAnOrder() throws Exception {
        when(orderPatchService.patch(eq("ORD-1"), any(), any())).thenReturn(response());

        mockMvc.perform(patch("/api/v1/orders/ORD-1")
                        .contentType("application/merge-patch+json")
                        .content("{\"externalReference\":\"CART-2\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"3\""))
                .andExpect(jsonPath("$.orderId").value("ORD-1"));
    }

    private OrderResponse response() {
        return new OrderResponse("ORD-1", 3L, OrderStatus.CREATED, "CART-1", "INR",
                LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 12),
                LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 26),
                1, 0, null, null, List.of(), new BigDecimal("4999.00"), null, List.of(),
                null, null, null, null);
    }
}
