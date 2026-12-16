package com.orderplatform.orderservice.api.dto.request;

import java.time.LocalDate;
import java.util.List;

import com.orderplatform.orderservice.domain.model.OrderStatus;

/**
 * The client-writable projection of an order, shared by create and replace.
 *
 * <p>{@code returnStartDate} is always derived by the server. A client may send it, but only to be
 * told it does not match the derived value.
 */
public interface OrderWriteRequest {

    String externalReference();

    String currency();

    LocalDate orderStartDate();

    LocalDate orderEndDate();

    LocalDate returnStartDate();

    LocalDate returnEndDate();

    Integer returnCount();

    OrderStatus status();

    CustomerDetailsRequest customerDetails();

    PaymentDetailsRequest paymentDetails();

    List<OrderItemRequest> items();
}
