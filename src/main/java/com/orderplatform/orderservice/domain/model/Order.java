package com.orderplatform.orderservice.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The order aggregate. One document per order, keyed by {@code orderId}.
 */
@Document("orders")
@CompoundIndex(name = "customer_created_at_idx", def = "{'customerDetails.customerId': 1, 'createdAt': -1}")
@CompoundIndex(name = "status_order_end_date_idx", def = "{'status': 1, 'orderEndDate': 1}")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order {

    @Id
    private String orderId;

    @Version
    private Long version;

    @Indexed(name = "external_reference_idx", unique = true, partialFilter = "{ 'externalReference': { $type: 'string' } }")
    private String externalReference;
    private String currency;
    private OrderStatus status;

    private LocalDate orderStartDate;
    private LocalDate orderEndDate;
    private LocalDate returnStartDate;
    private LocalDate returnEndDate;
    private int returnCount;
    private int returnsUsed;

    private CustomerDetails customerDetails;
    private PaymentDetails paymentDetails;
    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();
    private BigDecimal totalAmount;
    private FinancialSummary financialSummary;
    @Builder.Default
    private List<Exchange> exchanges = new ArrayList<>();

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    private Instant deliveredAt;

    @CreatedBy
    private String createdBy;
}
