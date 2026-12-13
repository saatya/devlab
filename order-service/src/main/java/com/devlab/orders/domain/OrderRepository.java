package com.devlab.orders.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data generates the implementation at startup from the METHOD NAMES.
 * findByCustomerId -> "select ... where customer_id = ?" with paging.
 *
 * @EntityGraph loads lines in the same query (a JOIN) to avoid the "N+1 query problem":
 * 1 query for the order + N queries for its lines. Classic interview question.
 */
public interface OrderRepository extends JpaRepository<Order, UUID> {

    Page<Order> findByCustomerId(String customerId, Pageable pageable);

    @EntityGraph(attributePaths = "lines")
    Optional<Order> findWithLinesById(UUID id);

    @EntityGraph(attributePaths = "lines")
    Optional<Order> findByIdempotencyKey(String idempotencyKey);
}
