package com.devlab.orders.domain;

import java.util.UUID;

/** Unchecked (extends RuntimeException): callers aren't forced to catch it; the web layer maps it to 409. */
public class InvalidStateTransitionException extends RuntimeException {
    public InvalidStateTransitionException(UUID orderId, OrderStatus from, OrderStatus to) {
        super("order %s cannot go from %s to %s".formatted(orderId, from, to));
    }
}
