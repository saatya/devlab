package com.devlab.orders.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Plain unit tests: no Spring, no database. These run in milliseconds. */
class OrderTest {

    private Order sampleOrder() {
        return Order.confirmed("cust-1", "key-12345678", 42L, List.of(
                new OrderLine("APL-1", 3, new BigDecimal("1.50")),
                new OrderLine("BAN-2", 1, new BigDecimal("0.25"))));
    }

    @Test
    void totalIsSumOfLinesWithExactDecimalMath() {
        assertThat(sampleOrder().getTotal()).isEqualByComparingTo("4.75");
    }

    @Test
    void newOrderIsConfirmed() {
        assertThat(sampleOrder().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cancelledOrderCannotBeShipped() {
        Order order = sampleOrder();
        order.cancel();
        assertThatThrownBy(order::ship)
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("CANCELLED to SHIPPED");
    }

    @Test
    void orderWithoutLinesIsRejected() {
        assertThatThrownBy(() -> Order.confirmed("c", "key-12345678", 1L, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void linesAreReadOnlyFromOutside() {
        assertThatThrownBy(() -> sampleOrder().getLines().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // One test method, many cases: a "parameterized test".
    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @CsvSource({
            "CONFIRMED, SHIPPED,   true",
            "CONFIRMED, CANCELLED, true",
            "SHIPPED,   CANCELLED, false",
            "CANCELLED, CONFIRMED, false"
    })
    void stateMachineRules(OrderStatus from, OrderStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }
}
