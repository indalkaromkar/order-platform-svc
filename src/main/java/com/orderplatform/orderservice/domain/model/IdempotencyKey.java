package com.orderplatform.orderservice.domain.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A claimed idempotency key. The key itself is the document id, so the claim is unique by
 * construction.
 */
@Document("idempotency_keys")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IdempotencyKey {

    public static final String STATE_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATE_COMPLETED = "COMPLETED";

    @Id
    private String key;

    private String requestHash;
    private String state;
    private Integer statusCode;
    private String responseBody;
    private Instant createdAt;

    @Indexed(name = "idempotency_expiry_idx", expireAfter = "24h")
    private Instant expiresAt;
}
