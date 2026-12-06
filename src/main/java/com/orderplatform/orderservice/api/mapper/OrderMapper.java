package com.orderplatform.orderservice.api.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import com.orderplatform.orderservice.api.dto.request.AddressRequest;
import com.orderplatform.orderservice.api.dto.request.CustomerDetailsRequest;
import com.orderplatform.orderservice.api.dto.request.OrderItemRequest;
import com.orderplatform.orderservice.api.dto.request.PaymentDetailsRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.api.dto.request.VendorDetailsRequest;
import com.orderplatform.orderservice.api.dto.response.CreateOrderResponse;
import com.orderplatform.orderservice.api.dto.response.ExchangeSummary;
import com.orderplatform.orderservice.api.dto.response.OrderResponse;
import com.orderplatform.orderservice.api.dto.response.PaymentDetailsResponse;
import com.orderplatform.orderservice.domain.model.Address;
import com.orderplatform.orderservice.domain.model.CustomerDetails;
import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.PaymentDetails;
import com.orderplatform.orderservice.domain.model.VendorDetails;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface OrderMapper {

    CustomerDetails toCustomerDetails(CustomerDetailsRequest request);

    CustomerDetailsRequest toCustomerDetailsRequest(CustomerDetails customerDetails);

    Address toAddress(AddressRequest request);

    AddressRequest toAddressRequest(Address address);

    VendorDetails toVendorDetails(VendorDetailsRequest request);

    VendorDetailsRequest toVendorDetailsRequest(VendorDetails vendorDetails);

    @Mapping(target = "status",
            expression = "java(request.status() == null ? com.orderplatform.orderservice.domain.model.PaymentStatus.PENDING : request.status())")
    PaymentDetails toPaymentDetails(PaymentDetailsRequest request);

    PaymentDetailsResponse toPaymentDetailsResponse(PaymentDetails payment);

    @Mapping(target = "exchangedQuantity", ignore = true)
    @Mapping(target = "source", ignore = true)
    @Mapping(target = "exchangeable",
            expression = "java(request.exchangeable() == null ? true : request.exchangeable())")
    @Mapping(target = "returnable",
            expression = "java(request.returnable() == null ? true : request.returnable())")
    @Mapping(target = "discount",
            expression = "java(request.discount() == null ? java.math.BigDecimal.ZERO : request.discount())")
    @Mapping(target = "tax", expression = "java(request.tax() == null ? java.math.BigDecimal.ZERO : request.tax())")
    OrderItem toOrderItem(OrderItemRequest request);

    @Mapping(target = "exchangeable", expression = "java(Boolean.valueOf(item.isExchangeable()))")
    @Mapping(target = "returnable", expression = "java(Boolean.valueOf(item.isReturnable()))")
    OrderItemRequest toOrderItemRequest(OrderItem item);

    ReplaceOrderRequest toReplaceRequest(Order order);

    OrderResponse toResponse(Order order);

    CreateOrderResponse toCreateResponse(Order order);

    ExchangeSummary toExchangeSummary(Exchange exchange);
}
