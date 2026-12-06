package com.orderplatform.orderservice.support;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.orderplatform.orderservice.api.dto.request.AddressRequest;
import com.orderplatform.orderservice.api.dto.request.CreateOrderRequest;
import com.orderplatform.orderservice.api.dto.request.CustomerDetailsRequest;
import com.orderplatform.orderservice.api.dto.request.ExchangeRequest;
import com.orderplatform.orderservice.api.dto.request.OrderItemRequest;
import com.orderplatform.orderservice.api.dto.request.PaymentDetailsRequest;
import com.orderplatform.orderservice.api.dto.request.ReplaceOrderRequest;
import com.orderplatform.orderservice.domain.model.CustomerDetails;
import com.orderplatform.orderservice.domain.model.ItemSource;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;
import com.orderplatform.orderservice.domain.model.PaymentDetails;
import com.orderplatform.orderservice.domain.model.PaymentMethod;
import com.orderplatform.orderservice.domain.model.PaymentStatus;

/**
 * Builders for the objects the tests need. Everything is static and immutable so a test only
 * states the part it cares about.
 */
public final class TestFixtures {

    public static final LocalDate START_DATE = LocalDate.of(2026, 12, 6);
    public static final LocalDate END_DATE = LocalDate.of(2026, 12, 12);
    public static final String CURRENCY = "INR";

    private TestFixtures() {
    }

    public static CustomerDetailsRequest customer() {
        return new CustomerDetailsRequest("CUST-1001", "Asha", "Patil", "asha@example.com", "+919800000000",
                address("12 MG Road"), address("44 FC Road"));
    }

    public static AddressRequest address(String line1) {
        return new AddressRequest(line1, null, "Pune", "MH", "411001", "IN");
    }

    public static OrderItemRequest item() {
        return new OrderItemRequest(null, "P-100", "TSHIRT-BLK-M", "Cotton T-Shirt", "APPAREL", 1,
                new BigDecimal("4499.00"), BigDecimal.ZERO, new BigDecimal("500.00"), true, true,
                Map.of("color", "black", "size", "M", "fit", "regular"), null);
    }

    public static OrderItemRequest itemWithId(String itemId) {
        OrderItemRequest item = item();
        return new OrderItemRequest(itemId, item.productId(), item.sku(), item.name(), item.category(), item.quantity(),
                item.unitPrice(), item.discount(), item.tax(), item.exchangeable(), item.returnable(),
                item.specifications(), item.vendorDetails());
    }

    public static PaymentDetailsRequest payment() {
        return new PaymentDetailsRequest(PaymentMethod.CARD, PaymentStatus.CAPTURED, new BigDecimal("4999.00"),
                CURRENCY, "TXN-77281", "tok_abc123", "VISA", "4242", null);
    }

    public static PaymentDetailsRequest payment(BigDecimal amount) {
        return new PaymentDetailsRequest(PaymentMethod.UPI, null, amount, CURRENCY, "TXN-88001", "tok_def456",
                null, null, null);
    }

    public static CreateOrderRequest createRequest() {
        return new CreateOrderRequest("CART-88231", CURRENCY, START_DATE, END_DATE, null, null, 1, null,
                customer(), payment(), List.of(item()));
    }

    public static ReplaceOrderRequest replaceRequest() {
        return new ReplaceOrderRequest("CART-88231", CURRENCY, START_DATE, END_DATE, null, null, 1, null,
                customer(), payment(), List.of(itemWithId("ITM-1")));
    }

    public static ExchangeRequest exchangeRequest() {
        return new ExchangeRequest("ITM-1", 1, null, "SIZE_MISMATCH", "Too tight", newItem(), null);
    }

    public static ExchangeRequest exchangeRequest(PaymentDetailsRequest paymentDetails) {
        return new ExchangeRequest("ITM-1", 1, null, "SIZE_MISMATCH", "Too tight", newItem(), paymentDetails);
    }

    public static OrderItemRequest newItem() {
        return new OrderItemRequest(null, "P-101", "TSHIRT-BLK-L", "Cotton T-Shirt (L)", "APPAREL", 1,
                new BigDecimal("4799.00"), BigDecimal.ZERO, new BigDecimal("540.00"), false, false,
                Map.of("color", "black", "size", "L", "fit", "regular"), null);
    }

    /** A delivered order with one exchangeable item. */
    public static Order deliveredOrder() {
        OrderItem orderItem = OrderItem.builder()
                .itemId("ITM-1")
                .productId("P-100")
                .sku("TSHIRT-BLK-M")
                .name("Cotton T-Shirt")
                .category("APPAREL")
                .quantity(2)
                .unitPrice(new BigDecimal("4499.00"))
                .discount(BigDecimal.ZERO)
                .tax(new BigDecimal("1000.00"))
                .exchangeable(true)
                .returnable(true)
                .exchangedQuantity(0)
                .source(ItemSource.ORDER)
                .specifications(Map.of("color", "black", "size", "M", "fit", "regular"))
                .build();

        return Order.builder()
                .orderId("ORD-20261206-ABCDEFGHJKM")
                .version(0L)
                .status(OrderStatus.DELIVERED)
                .currency(CURRENCY)
                .externalReference("CART-88231")
                .orderStartDate(START_DATE)
                .orderEndDate(END_DATE)
                .returnStartDate(END_DATE.plusDays(1))
                .returnEndDate(END_DATE.plusDays(14))
                .returnCount(2)
                .returnsUsed(0)
                .customerDetails(CustomerDetails.builder().customerId("CUST-1001").build())
                .paymentDetails(PaymentDetails.builder()
                        .method(PaymentMethod.CARD)
                        .status(PaymentStatus.CAPTURED)
                        .amount(new BigDecimal("9998.00"))
                        .currency(CURRENCY)
                        .build())
                .items(List.of(orderItem))
                .totalAmount(new BigDecimal("9998.00"))
                .build();
    }
}
