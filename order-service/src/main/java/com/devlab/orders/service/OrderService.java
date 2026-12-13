package com.devlab.orders.service;

import com.devlab.orders.domain.Order;
import com.devlab.orders.domain.OrderLine;
import com.devlab.orders.domain.OrderRepository;
import com.devlab.orders.inventory.InventoryClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The use cases of the order domain.
 *
 * THE MOST IMPORTANT DESIGN DECISION IN THIS FILE:
 * We do NOT hold a database transaction open while calling another service over HTTP.
 * A slow inventory call would keep a DB connection busy; 10 slow calls = pool exhausted = outage.
 * So the flow is:
 *   1. call inventory (no transaction)
 *   2. save the order in a SHORT transaction
 *   3. if step 2 fails, COMPENSATE by releasing the reservation (a tiny "saga").
 *
 * Why TransactionTemplate instead of @Transactional here?
 * @Transactional works through a Spring PROXY. If placeOrder() called a @Transactional
 * method on `this`, the call would skip the proxy and run WITHOUT a transaction
 * ("self-invocation" pitfall). TransactionTemplate makes the boundary explicit.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orders;
    private final InventoryClient inventory;
    private final TransactionTemplate tx;
    private final MeterRegistry metrics;

    public OrderService(OrderRepository orders, InventoryClient inventory,
                        TransactionTemplate tx, MeterRegistry metrics) {
        this.orders = orders;
        this.inventory = inventory;
        this.tx = tx;
        this.metrics = metrics;
    }

    public record PlaceOrderCommand(String customerId, List<InventoryClient.Item> items) { }

    public record PlaceOrderResult(Order order, boolean created) { }

    public PlaceOrderResult placeOrder(PlaceOrderCommand cmd, String idempotencyKey) {
        // Idempotency: a retried request returns the original order, no double charge.
        var existing = orders.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            metrics.counter("orders.placed", "result", "replayed").increment();
            return new PlaceOrderResult(existing.get(), false);
        }

        // 1. Reserve stock remotely. Inventory is ALSO idempotent on the same key,
        //    so a retry after a crash here cannot reserve twice.
        //    The idempotency key doubles as the order reference on the inventory side.
        InventoryClient.Reservation reservation =
                inventory.reserve(idempotencyKey, cmd.items(), idempotencyKey);

        // Prices come from inventory (the source of truth), never from the client request.
        List<OrderLine> lines = reservation.lines().stream()
                .map(l -> new OrderLine(l.sku(), l.quantity(), l.unitPrice()))
                .toList();

        try {
            // 2. Short local transaction.
            Order saved = tx.execute(status ->
                    orders.save(Order.confirmed(cmd.customerId(), idempotencyKey, reservation.id(), lines)));
            metrics.counter("orders.placed", "result", "created").increment();
            log.info("order placed id={} reservation={}", saved.getId(), reservation.id());
            return new PlaceOrderResult(saved, true);
        } catch (RuntimeException e) {
            // 3. Compensation: don't leave stock locked for an order that doesn't exist.
            log.error("saving order failed, releasing reservation {}", reservation.id(), e);
            safeRelease(reservation.id());
            metrics.counter("orders.placed", "result", "failed").increment();
            throw e;
        }
    }

    public Order getOrder(UUID id) {
        return orders.findWithLinesById(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    public Page<Order> listOrders(String customerId, Pageable pageable) {
        return orders.findByCustomerId(customerId, pageable);
    }

    public Order cancelOrder(UUID id) {
        Order cancelled = tx.execute(status -> {
            Order order = getOrder(id);
            order.cancel();            // throws if the state machine forbids it
            return orders.save(order); // @Version check happens on flush/commit
        });
        // After commit: give the stock back. Inventory's release is idempotent,
        // so if this fails, an operator (or a retry job) can safely call it again.
        safeRelease(cancelled.getReservationId());
        return cancelled;
    }

    private void safeRelease(Long reservationId) {
        if (reservationId == null) {
            return;
        }
        try {
            inventory.release(reservationId);
        } catch (RuntimeException e) {
            log.error("MANUAL ACTION: reservation {} could not be released", reservationId, e);
        }
    }

    public static class OrderNotFoundException extends RuntimeException {
        public OrderNotFoundException(UUID id) {
            super("order " + id + " not found");
        }
    }
}
