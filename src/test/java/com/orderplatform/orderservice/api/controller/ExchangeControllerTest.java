package com.orderplatform.orderservice.api.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.orderplatform.orderservice.api.dto.request.ExchangeRequest;
import com.orderplatform.orderservice.api.dto.response.ExchangeResponse;
import com.orderplatform.orderservice.api.dto.response.ExchangeSummary;
import com.orderplatform.orderservice.api.mapper.OrderMapper;
import com.orderplatform.orderservice.config.JacksonConfig;
import com.orderplatform.orderservice.domain.model.Balance;
import com.orderplatform.orderservice.domain.model.BalanceDirection;
import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.ExchangeStatus;
import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.Violation;
import com.orderplatform.orderservice.service.ExchangeService;

@WebMvcTest(ExchangeController.class)
@Import(JacksonConfig.class)
class ExchangeControllerTest {

    private static final String EXCHANGE = """
            {
              "originalItemId": "ITM-1",
              "quantity": 1,
              "reasonCode": "SIZE_MISMATCH",
              "reasonText": "Too tight",
              "newItem": {
                "productId": "P-101", "sku": "TSHIRT-BLK-L", "name": "Cotton T-Shirt (L)", "category": "APPAREL",
                "quantity": 1, "unitPrice": 4799.00, "discount": 0.00, "tax": 540.00
              }
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExchangeService exchangeService;

    @MockitoBean
    private OrderMapper orderMapper;

    @Test
    void createsAnExchange() throws Exception {
        when(exchangeService.exchange(eq("ORD-1"), any(ExchangeRequest.class), eq(false), eq("key-1")))
                .thenReturn(response(ExchangeStatus.CONFIRMED));

        mockMvc.perform(post("/api/v1/orders/ORD-1/exchanges")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXCHANGE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exchangeId").value("EXC-1"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.balance.direction").value("REFUND_TO_CUSTOMER"));
    }

    @Test
    void answersADryRunWithTwoHundred() throws Exception {
        when(exchangeService.exchange(eq("ORD-1"), any(ExchangeRequest.class), eq(true), any()))
                .thenReturn(response(ExchangeStatus.PREVIEW));

        mockMvc.perform(post("/api/v1/orders/ORD-1/exchanges")
                        .param("dryRun", "true")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXCHANGE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREVIEW"));
    }

    @Test
    void answersAnInsufficientPaymentWithAProblemDocument() throws Exception {
        when(exchangeService.exchange(eq("ORD-1"), any(ExchangeRequest.class), eq(false), any()))
                .thenThrow(new BusinessValidationException(
                        List.of(new Violation("paymentDetails.amount", "EXCHANGE_PAYMENT_INSUFFICIENT",
                                "The payment is lower than the price difference of 340.00"))));

        mockMvc.perform(post("/api/v1/orders/ORD-1/exchanges")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXCHANGE))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.violations[0].code").value("EXCHANGE_PAYMENT_INSUFFICIENT"));
    }

    @Test
    void rejectsAnExchangeWithoutANewItem() throws Exception {
        mockMvc.perform(post("/api/v1/orders/ORD-1/exchanges")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalItemId\":\"ITM-1\",\"quantity\":1,\"reasonCode\":\"SIZE_MISMATCH\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.violations[0].code").value("NOT_NULL"));
    }

    @Test
    void listsTheExchangesOfAnOrder() throws Exception {
        when(exchangeService.exchangesOf("ORD-1")).thenReturn(List.of(
                Exchange.builder().exchangeId("EXC-1").originalItemId("ITM-1").quantity(1).build()));
        when(orderMapper.toExchangeSummary(any(Exchange.class))).thenReturn(new ExchangeSummary(
                "EXC-1", "ITM-1", 1, "SIZE_MISMATCH", "Too tight",
                new BigDecimal("340.00"), new BigDecimal("500.00"),
                Balance.builder().amount(new BigDecimal("160.00")).currency("INR")
                        .direction(BalanceDirection.REFUND_TO_CUSTOMER).build(),
                ExchangeStatus.CONFIRMED, null));

        mockMvc.perform(get("/api/v1/orders/ORD-1/exchanges"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].exchangeId").value("EXC-1"))
                .andExpect(jsonPath("$[0].priceDifference").value(340.00));
    }

    @Test
    void passesTheIdempotencyKeyToTheService() throws Exception {
        when(exchangeService.exchange(eq("ORD-1"), any(ExchangeRequest.class), eq(false), eq("key-9")))
                .thenReturn(response(ExchangeStatus.CONFIRMED));

        mockMvc.perform(post("/api/v1/orders/ORD-1/exchanges")
                        .header("Idempotency-Key", "key-9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXCHANGE))
                .andExpect(status().isCreated());

        verify(exchangeService).exchange(eq("ORD-1"), any(ExchangeRequest.class), eq(false), eq("key-9"));
    }

    private ExchangeResponse response(ExchangeStatus status) {
        return new ExchangeResponse("EXC-1", "ORD-1", status,
                new BigDecimal("4999.00"), new BigDecimal("5339.00"), new BigDecimal("340.00"),
                new BigDecimal("500.00"),
                Balance.builder().amount(new BigDecimal("160.00")).currency("INR")
                        .direction(BalanceDirection.REFUND_TO_CUSTOMER).build(),
                1, 0);
    }
}
