package com.orderplatform.orderservice.repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import com.orderplatform.orderservice.domain.model.Exchange;
import com.orderplatform.orderservice.domain.model.FinancialSummary;
import com.orderplatform.orderservice.domain.model.Order;
import com.orderplatform.orderservice.domain.model.OrderItem;
import com.orderplatform.orderservice.domain.model.OrderStatus;

public class OrderRepositoryCustomImpl implements OrderRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    public OrderRepositoryCustomImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public Page<Order> search(String customerId,
                              OrderStatus status,
                              Instant createdFrom,
                              Instant createdTo,
                              String externalReference,
                              Pageable pageable) {
        List<Criteria> filters = new ArrayList<>();
        if (customerId != null && !customerId.isBlank()) {
            filters.add(Criteria.where("customerDetails.customerId").is(customerId));
        }
        if (status != null) {
            filters.add(Criteria.where("status").is(status));
        }
        if (createdFrom != null || createdTo != null) {
            Criteria createdAt = Criteria.where("createdAt");
            if (createdFrom != null) {
                createdAt.gte(createdFrom);
            }
            if (createdTo != null) {
                createdAt.lte(createdTo);
            }
            filters.add(createdAt);
        }
        if (externalReference != null && !externalReference.isBlank()) {
            filters.add(Criteria.where("externalReference").is(externalReference));
        }

        Query query = new Query();
        if (!filters.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(filters.toArray(Criteria[]::new)));
        }

        long total = mongoTemplate.count(query, Order.class);
        query.with(pageable);
        List<Order> content = mongoTemplate.find(query, Order.class);
        return new PageImpl<>(content, pageable, total);
    }

    @Override
    public Order applyExchange(String orderId,
                               long expectedVersion,
                               int maxReturns,
                               List<Exchange> exchanges,
                               List<OrderItem> items,
                               FinancialSummary financialSummary,
                               Instant updatedAt) {
        Query query = Query.query(Criteria.where("_id").is(orderId)
                .and("version").is(expectedVersion)
                .and("returnsUsed").lt(maxReturns));

        Update update = new Update()
                .set("exchanges", exchanges)
                .set("items", items)
                .set("financialSummary", financialSummary)
                .inc("returnsUsed", 1)
                .set("updatedAt", updatedAt)
                .inc("version", 1);

        return mongoTemplate.findAndModify(query, update,
                FindAndModifyOptions.options().returnNew(true), Order.class);
    }
}
