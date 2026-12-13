package com.devlab.orders.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.devlab.orders.domain.Order;
import com.devlab.orders.domain.OrderRepository;
import com.devlab.orders.inventory.InventoryClient;
import com.devlab.orders.inventory.InventoryClient.Item;
import com.devlab.orders.inventory.InventoryClient.ReservedLine;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Unit test of the service with MOCKS for its collaborators.
 * Pattern for every test: Arrange (given) -> Act (when) -> Assert (then).
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock OrderRepository repository;
    @Mock InventoryClient inventory;

    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    OrderService service;

    @BeforeEach
    void setUp() {
        // A TransactionTemplate over a mock manager just runs the callback: no real DB needed.
        var tx = new TransactionTemplate(mock(PlatformTransactionManager.class));
        service = new OrderService(repository, inventory, tx, metrics);
    }

    private OrderService.PlaceOrderCommand command() {
        return new OrderService.PlaceOrderCommand("cust-1", List.of(new Item("APL-1", 2)));
    }

    @Test
    void placesOrderUsingPricesFromInventory() {
        when(repository.findByIdempotencyKey("key-00000001")).thenReturn(Optional.empty());
        when(inventory.reserve(anyString(), any(), anyString())).thenReturn(
                new InventoryClient.Reservation(7L, List.of(new ReservedLine("APL-1", 2, new BigDecimal("1.50")))));
        when(repository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        var result = service.placeOrder(command(), "key-00000001");

        assertThat(result.created()).isTrue();
        assertThat(result.order().getTotal()).isEqualByComparingTo("3.00");
        assertThat(result.order().getReservationId()).isEqualTo(7L);
        assertThat(metrics.counter("orders.placed", "result", "created").count()).isEqualTo(1.0);
    }

    @Test
    void replayReturnsExistingOrderWithoutCallingInventory() {
        Order existing = Order.confirmed("cust-1", "key-00000002", 1L,
                List.of(new com.devlab.orders.domain.OrderLine("APL-1", 1, BigDecimal.ONE)));
        when(repository.findByIdempotencyKey("key-00000002")).thenReturn(Optional.of(existing));

        var result = service.placeOrder(command(), "key-00000002");

        assertThat(result.created()).isFalse();
        verify(inventory, never()).reserve(anyString(), any(), anyString());
    }

    @Test
    void failedSaveReleasesTheReservation() {
        when(repository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(inventory.reserve(anyString(), any(), anyString())).thenReturn(
                new InventoryClient.Reservation(9L, List.of(new ReservedLine("APL-1", 2, BigDecimal.ONE))));
        when(repository.save(any(Order.class))).thenThrow(new DataIntegrityViolationException("boom"));

        assertThatThrownBy(() -> service.placeOrder(command(), "key-00000003"))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(inventory).release(9L); // the compensation ran
    }

    @Test
    void stockProblemPropagatesAndNothingIsSaved() {
        when(repository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(inventory.reserve(anyString(), any(), anyString()))
                .thenThrow(new InventoryClient.StockUnavailableException("BAN-2 short"));

        assertThatThrownBy(() -> service.placeOrder(command(), "key-00000004"))
                .isInstanceOf(InventoryClient.StockUnavailableException.class);
        verify(repository, never()).save(any());
    }
}
