package com.orderplatform.orderservice.repository;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.orderplatform.orderservice.domain.model.IdempotencyKey;

public interface IdempotencyKeyRepository extends MongoRepository<IdempotencyKey, String> {
}
