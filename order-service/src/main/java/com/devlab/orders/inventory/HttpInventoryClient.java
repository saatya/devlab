package com.devlab.orders.inventory;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * "Adapter": talks HTTP+JSON to inventory-service (the Python app).
 *
 * Note the contract translation: Python uses snake_case ("order_id", "unit_price"),
 * Java uses camelCase. @JsonProperty maps between them at the boundary only.
 * (Jackson 3 kept the annotation package com.fasterxml.jackson.annotation.)
 */
@Component
public class HttpInventoryClient implements InventoryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpInventoryClient.class);
    private final RestClient restClient;

    // Constructor injection: dependencies are explicit, final, and easy to fake in tests.
    public HttpInventoryClient(RestClient inventoryRestClient) {
        this.restClient = inventoryRestClient;
    }

    @Override
    public Reservation reserve(String orderRef, List<Item> items, String idempotencyKey) {
        var body = new ReserveRequest(orderRef, items);
        try {
            ReserveResponse response = restClient.post()
                    .uri("/api/v1/reservations")
                    .header("Idempotency-Key", idempotencyKey)
                    .body(body)
                    .retrieve()
                    // 404 (unknown sku) and 409 (insufficient stock) are business answers.
                    .onStatus(status -> status.value() == HttpStatus.CONFLICT.value()
                                    || status.value() == HttpStatus.NOT_FOUND.value(),
                            (request, resp) -> {
                                String detail = StreamUtils.copyToString(resp.getBody(), StandardCharsets.UTF_8);
                                throw new StockUnavailableException(detail);
                            })
                    .body(ReserveResponse.class);
            if (response == null) {
                throw new InventoryUnavailableException("empty response from inventory", null);
            }
            return response.toDomain();
        } catch (RestClientException e) {
            // timeouts, connection refused, 5xx -> technical failure
            log.warn("inventory reserve failed: {}", e.getMessage());
            throw new InventoryUnavailableException("inventory service unavailable", e);
        }
    }

    @Override
    public void release(long reservationId) {
        try {
            restClient.post()
                    .uri("/api/v1/reservations/{id}/release", reservationId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new InventoryUnavailableException("could not release reservation " + reservationId, e);
        }
    }

    // ---- wire format (private to the adapter) ----
    record ReserveRequest(@JsonProperty("order_id") String orderId, List<Item> items) { }

    record WireLine(String sku, int quantity, @JsonProperty("unit_price") BigDecimal unitPrice) { }

    record ReserveResponse(long id, List<WireLine> lines) {
        Reservation toDomain() {
            return new Reservation(id, lines.stream()
                    .map(l -> new ReservedLine(l.sku(), l.quantity(), l.unitPrice()))
                    .toList());
        }
    }
}
