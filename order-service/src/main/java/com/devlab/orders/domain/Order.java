package com.devlab.orders.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * JPA entity = a Java class mapped to a table (like a SQLAlchemy model).
 *
 * Design choices:
 * - Table is "orders" because ORDER is a reserved SQL word.
 * - No public setters. State changes only through methods that enforce rules
 *   (confirm, cancel, ship). This is "encapsulation" doing real work.
 * - @Version = optimistic locking. Two users editing the same order at once:
 *   the second save fails with ObjectOptimisticLockingFailureException instead of
 *   silently overwriting the first. We turn that into HTTP 409.
 * - BigDecimal for money. Never double: 0.1 + 0.2 != 0.3 in floating point.
 */
@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 64)
    private String customerId;

    @Column(nullable = false, unique = true, length = 64)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING) // store "CONFIRMED", not 0: survives reordering the enum
    @Column(nullable = false, length = 16)
    private OrderStatus status;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    private Long reservationId;

    @Version
    private long version;

    @Column(nullable = false)
    private Instant createdAt;

    // mappedBy: the FK column lives on order_lines. cascade ALL + orphanRemoval:
    // lines are saved/deleted together with their order (aggregate root pattern).
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderLine> lines = new ArrayList<>();

    protected Order() {
        // JPA needs a no-arg constructor; protected so application code can't misuse it
    }

    /** Factory method: the only way to create a valid order. */
    public static Order confirmed(String customerId, String idempotencyKey, long reservationId, List<OrderLine> lines) {
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("an order needs at least one line");
        }
        Order order = new Order();
        order.customerId = customerId;
        order.idempotencyKey = idempotencyKey;
        order.reservationId = reservationId;
        order.status = OrderStatus.CONFIRMED;
        order.createdAt = Instant.now();
        lines.forEach(order::addLine);
        order.total = lines.stream()
                .map(OrderLine::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return order;
    }

    private void addLine(OrderLine line) {
        line.attachTo(this); // keep BOTH sides of the relationship in sync
        lines.add(line);
    }

    public void cancel() {
        transitionTo(OrderStatus.CANCELLED);
    }

    public void ship() {
        transitionTo(OrderStatus.SHIPPED);
    }

    private void transitionTo(OrderStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new InvalidStateTransitionException(id, status, target);
        }
        status = target;
    }

    public UUID getId() { return id; }
    public String getCustomerId() { return customerId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public OrderStatus getStatus() { return status; }
    public BigDecimal getTotal() { return total; }
    public Long getReservationId() { return reservationId; }
    public Instant getCreatedAt() { return createdAt; }
    public List<OrderLine> getLines() { return Collections.unmodifiableList(lines); }
}
