package com.devlab.orders.domain;

/**
 * A tiny state machine. Enums in Java can hold behaviour, not just names.
 *
 *   CONFIRMED --> SHIPPED
 *   CONFIRMED --> CANCELLED
 *   SHIPPED / CANCELLED are final.
 *
 * Keeping the rules HERE (not scattered in controllers) means one place to read,
 * one place to test, impossible to bypass.
 */
public enum OrderStatus {
    CONFIRMED, SHIPPED, CANCELLED;

    public boolean canTransitionTo(OrderStatus target) {
        // "switch expression" (Java 14+): returns a value, and the compiler checks
        // that every enum constant is handled.
        return switch (this) {
            case CONFIRMED -> target == SHIPPED || target == CANCELLED;
            case SHIPPED, CANCELLED -> false;
        };
    }
}
