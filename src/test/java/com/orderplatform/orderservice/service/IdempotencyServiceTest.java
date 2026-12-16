package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.orderplatform.orderservice.domain.model.IdempotencyKey;
import com.orderplatform.orderservice.exception.ConflictException;
import com.orderplatform.orderservice.repository.IdempotencyKeyRepository;

import org.springframework.dao.DuplicateKeyException;

import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    @Mock
    private IdempotencyKeyRepository repository;

    private IdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        idempotencyService = new IdempotencyService(repository, JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneId.of("Asia/Kolkata")));
    }

    @Test
    void hashesTheSamePayloadToTheSameValue() {
        assertThat(idempotencyService.hash("payload")).isEqualTo(idempotencyService.hash("payload"));
    }

    @Test
    void hashesDifferentPayloadsToDifferentValues() {
        assertThat(idempotencyService.hash("payload")).isNotEqualTo(idempotencyService.hash("other"));
    }

    @Test
    void claimsAKeyThatIsNotInUseYet() {
        assertThat(idempotencyService.claim("key-1", "hash")).isNull();

        verify(repository).insert(any(IdempotencyKey.class));
    }

    @Test
    void replaysTheStoredResponseOfACompletedKey() {
        when(repository.insert(any(IdempotencyKey.class))).thenThrow(new DuplicateKeyException("dup"));
        when(repository.findById("key-1")).thenReturn(Optional.of(completed("key-1", "hash")));

        IdempotencyService.StoredResponse stored = idempotencyService.claim("key-1", "hash");

        assertThat(stored.statusCode()).isEqualTo(201);
        assertThat(stored.body()).isEqualTo("{\"orderId\":\"ORD-1\"}");
    }

    @Test
    void rejectsAKeyThatIsStillInFlight() {
        when(repository.insert(any(IdempotencyKey.class))).thenThrow(new DuplicateKeyException("dup"));
        when(repository.findById("key-1")).thenReturn(Optional.of(
                IdempotencyKey.builder()
                        .key("key-1")
                        .requestHash("hash")
                        .state(IdempotencyKey.STATE_IN_PROGRESS)
                        .build()));

        assertThatThrownBy(() -> idempotencyService.claim("key-1", "hash"))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS"));
    }

    @Test
    void rejectsAKeyThatWasUsedForAnotherPayload() {
        when(repository.insert(any(IdempotencyKey.class))).thenThrow(new DuplicateKeyException("dup"));
        when(repository.findById("key-1")).thenReturn(Optional.of(completed("key-1", "other-hash")));

        assertThatThrownBy(() -> idempotencyService.claim("key-1", "hash"))
                .isInstanceOf(ConflictException.class)
                .satisfies(exception -> assertThat(((ConflictException) exception).getCode())
                        .isEqualTo("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void letsTheCallerRetryWhenTheKeyExpiredBetweenTheInsertAndTheRead() {
        when(repository.insert(any(IdempotencyKey.class))).thenThrow(new DuplicateKeyException("dup"));
        when(repository.findById("key-1")).thenReturn(Optional.empty());

        assertThat(idempotencyService.claim("key-1", "hash")).isNull();
    }

    @Test
    void storesTheResponseOfACompletedClaim() {
        IdempotencyKey claim = IdempotencyKey.builder()
                .key("key-1")
                .requestHash("hash")
                .state(IdempotencyKey.STATE_IN_PROGRESS)
                .createdAt(NOW)
                .build();
        when(repository.findById("key-1")).thenReturn(Optional.of(claim));
        when(repository.save(any(IdempotencyKey.class))).thenAnswer(invocation -> invocation.getArgument(0));

        idempotencyService.complete("key-1", 201, "{}");

        assertThat(claim.getState()).isEqualTo(IdempotencyKey.STATE_COMPLETED);
        assertThat(claim.getStatusCode()).isEqualTo(201);
        assertThat(claim.getResponseBody()).isEqualTo("{}");
        assertThat(claim.getRequestHash()).isEqualTo("hash");
        verify(repository).save(claim);
    }

    @Test
    void releasesAClaimSoThatTheKeyCanBeUsedAgain() {
        idempotencyService.release("key-1");

        verify(repository).deleteById("key-1");
    }

    private IdempotencyKey completed(String key, String hash) {
        return IdempotencyKey.builder()
                .key(key)
                .requestHash(hash)
                .state(IdempotencyKey.STATE_COMPLETED)
                .statusCode(201)
                .responseBody("{\"orderId\":\"ORD-1\"}")
                .build();
    }
}
