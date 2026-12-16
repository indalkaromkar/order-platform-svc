package com.orderplatform.orderservice.repository;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.orderplatform.orderservice.domain.model.Order;

public interface OrderRepository extends MongoRepository<Order, String>, OrderRepositoryCustom {
}
