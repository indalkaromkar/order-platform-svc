package com.orderplatform.orderservice.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Who the order belongs to.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerDetails {

    private String customerId;
    private String firstName;
    private String lastName;
    private String email;
    private String phone;
    private Address billingAddress;
    private Address shippingAddress;
}
