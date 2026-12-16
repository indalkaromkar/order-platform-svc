package com.orderplatform.orderservice.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The vendor that fulfils a line.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VendorDetails {

    private String vendorId;
    private String vendorName;
    private String vendorSku;
    private String contactEmail;
    private String fulfilmentCenter;
}
