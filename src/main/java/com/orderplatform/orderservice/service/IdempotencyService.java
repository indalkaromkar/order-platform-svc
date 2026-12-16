package com.orderplatform.orderservice.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.orderplatform.orderservice.domain.model.IdempotencyKey;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.repository.IdempotencyKeyRepository;

import tools.jackson.databind.json.JsonMapper;

/**
 * Makes {@code Idempotency-Key} work across retries of the same create request.
 *
 * <p>The key is the id of a document in {@code idempotency_keys}, so the claim is unique by
 * construction. A key that is already completed replays the stored response; a key that is in
 * flight is a conflict; a key that was used for a different payload is a conflict as well.
 */
@Service
public class IdempotencyService {

    public static final String IDEMPOTENCY_KEY_REUSED = "IDEMPOTENCY_KEY_REUSED";
    public static final String IDEMPOTENCY_KEY_IN_PROGRESS = "IDEMPOTENCY_KEY_IN_PROGRESS";

    private static final Duration RETENTION = Duration.ofHours(24);

    private final IdempotencyKeyRepository repository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public IdempotencyService(IdempotencyKeyRepository repository, JsonMapper jsonMapper, Clock clock) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** A response that was stored under an idempotency key. */
    public record StoredResponse(int statusCode, String body) {
    }

    /** A stable fingerprint of the request payload, used to detect a key reuse with a new payload. */
    public String hash(Object request) {
        byte[] canonical = jsonMapper.writeValueAsBytes(request);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Claims the key for this request.
     *
     * @return the stored response of an earlier identical request, or {@code null} when the caller
     *         may proceed
     * @throws ConflictException if the key is in flight or was used for a different payload
     */
    public StoredResponse claim(String key, String requestHash) {
        Instant now = Instant.now(clock);
        IdempotencyKey claim = IdempotencyKey.builder()
                .key(key)
                .requestHash(requestHash)
                .state(IdempotencyKey.STATE_IN_PROGRESS)
                .createdAt(now)
                .expiresAt(now.plus(RETENTION))
                .build();

        try {
            repository.insert(claim);
            return null;
        } catch (DuplicateKeyException e) {
            IdempotencyKey existing = repository.findById(key).orElse(null);
            if (existing == null) {
                // The key expired between the insert and the read; the caller may retry the claim.
                return null;
            }
            if (!requestHash.equals(existing.getRequestHash())) {
                throw new ConflictException(IDEMPOTENCY_KEY_REUSED,
                        "Idempotency key '" + key + "' was already used for a different request payload");
            }
            if (IdempotencyKey.STATE_COMPLETED.equals(existing.getState())) {
                return new StoredResponse(
                        existing.getStatusCode() == null ? 200 : existing.getStatusCode(),
                        existing.getResponseBody());
            }
            throw new ConflictException(IDEMPOTENCY_KEY_IN_PROGRESS,
                    "Idempotency key '" + key + "' is still being processed");
        }
    }

    /** Stores the response so that a later retry can replay it. */
    public void complete(String key, int statusCode, String body) {
        Instant now = Instant.now(clock);
        IdempotencyKey completed = repository.findById(key).orElseGet(() -> IdempotencyKey.builder()
                .key(key)
                .createdAt(now)
                .expiresAt(now.plus(RETENTION))
                .build());
        completed.setState(IdempotencyKey.STATE_COMPLETED);
        completed.setStatusCode(statusCode);
        completed.setResponseBody(body);
        repository.save(completed);
    }

    /** Releases a claim so that the same key can be used again after a failed attempt. */
    public void release(String key) {
        repository.deleteById(key);
    }
}
