package com.devlab.orders.web;

import com.devlab.orders.domain.Order;
import com.devlab.orders.inventory.InventoryClient;
import com.devlab.orders.service.OrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller: HTTP in, HTTP out. No business rules here.
 * Request/response DTOs are records nested at the bottom: the API contract is
 * separate from the JPA entity, so DB changes don't break clients (and we never
 * accidentally expose internal fields like `version`).
 */
@RestController
@RequestMapping("/api/v1/orders")
@Validated
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> create(
            @RequestHeader("Idempotency-Key") @Size(min = 8, max = 64) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {

        var items = request.items().stream()
                .map(i -> new InventoryClient.Item(i.sku(), i.quantity()))
                .toList();
        var result = service.placeOrder(new OrderService.PlaceOrderCommand(request.customerId(), items), idempotencyKey);
        var body = OrderResponse.from(result.order());

        return result.created()
                ? ResponseEntity.created(URI.create("/api/v1/orders/" + body.id())).body(body) // 201 + Location
                : ResponseEntity.ok(body);                                                     // 200 replay
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable UUID id) {
        return OrderResponse.from(service.getOrder(id));
    }

    @GetMapping
    public PageResponse<OrderSummary> list(@RequestParam String customerId,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") @Max(100) int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.from(service.listOrders(customerId, pageable).map(OrderSummary::from));
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@PathVariable UUID id) {
        return OrderResponse.from(service.cancelOrder(id));
    }

    // ===== DTOs (records) with Bean Validation annotations =====

    public record CreateOrderRequest(
            @NotBlank @Size(max = 64) String customerId,
            @NotEmpty @Size(max = 50) List<@Valid LineRequest> items) { }

    public record LineRequest(
            @NotBlank @Pattern(regexp = "^[A-Z0-9-]{3,32}$") String sku,
            @Positive @Max(1000) int quantity) { }

    public record LineResponse(String sku, int quantity, BigDecimal unitPrice) { }

    public record OrderResponse(UUID id, String customerId, String status, BigDecimal total,
                                Instant createdAt, List<LineResponse> lines) {
        static OrderResponse from(Order o) {
            return new OrderResponse(o.getId(), o.getCustomerId(), o.getStatus().name(), o.getTotal(),
                    o.getCreatedAt(),
                    o.getLines().stream()
                            .map(l -> new LineResponse(l.getSku(), l.getQuantity(), l.getUnitPrice()))
                            .toList());
        }
    }

    /** List view without lines: avoids loading every line of every order (N+1). */
    public record OrderSummary(UUID id, String status, BigDecimal total, Instant createdAt) {
        static OrderSummary from(Order o) {
            return new OrderSummary(o.getId(), o.getStatus().name(), o.getTotal(), o.getCreatedAt());
        }
    }

    /**
     * Our own page shape. Returning Spring's Page directly serializes internal
     * implementation details (Spring Data warns about this), so we expose a stable DTO.
     */
    public record PageResponse<T>(List<T> items, int page, int size, long total) {
        static <T> PageResponse<T> from(Page<T> p) {
            return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements());
        }
    }
}
