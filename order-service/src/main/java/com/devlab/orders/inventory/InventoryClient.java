package com.devlab.orders.inventory;

import java.math.BigDecimal;
import java.util.List;

/**
 * "Port": what the order service NEEDS from inventory, in its own words.
 * The HTTP details live in the "adapter" (HttpInventoryClient).
 *
 * Why an interface? (1) unit tests use a Mockito mock instead of a real server,
 * (2) if inventory moves from REST to gRPC or Kafka, only the adapter changes.
 * This is the Dependency Inversion principle (the "D" in SOLID).
 */
public interface InventoryClient {

    Reservation reserve(String orderRef, List<Item> items, String idempotencyKey);

    void release(long reservationId);

    record Item(String sku, int quantity) { }

    record ReservedLine(String sku, int quantity, BigDecimal unitPrice) { }

    record Reservation(long id, List<ReservedLine> lines) { }

    /** Business refusal (out of stock / unknown sku): the client should NOT retry. */
    class StockUnavailableException extends RuntimeException {
        public StockUnavailableException(String message) { super(message); }
    }

    /** Technical failure (timeout, 5xx, connection refused): safe to retry later. */
    class InventoryUnavailableException extends RuntimeException {
        public InventoryUnavailableException(String message, Throwable cause) { super(message, cause); }
    }
}
