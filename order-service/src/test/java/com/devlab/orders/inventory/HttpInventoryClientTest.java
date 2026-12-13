package com.devlab.orders.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Tests the HTTP adapter against a FAKE server (MockRestServiceServer).
 * Verifies the wire contract with the Python service: snake_case JSON, the
 * Idempotency-Key header, and how each status code is translated.
 */
class HttpInventoryClientTest {

    MockRestServiceServer server;
    HttpInventoryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://inventory");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpInventoryClient(builder.build());
    }

    @Test
    void reserveSendsSnakeCaseAndParsesResponse() {
        server.expect(requestTo("http://inventory/api/v1/reservations"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "key-00000001"))
                .andExpect(content().json("""
                        {"order_id":"key-00000001","items":[{"sku":"APL-1","quantity":2}]}
                        """))
                .andRespond(withSuccess("""
                        {"id":5,"order_id":"key-00000001","status":"RESERVED",
                         "lines":[{"sku":"APL-1","quantity":2,"unit_price":"1.50"}],"total":"3.00"}
                        """, MediaType.APPLICATION_JSON));

        var reservation = client.reserve("key-00000001", List.of(new InventoryClient.Item("APL-1", 2)), "key-00000001");

        assertThat(reservation.id()).isEqualTo(5L);
        assertThat(reservation.lines().getFirst().unitPrice()).isEqualByComparingTo("1.50");
        server.verify();
    }

    @Test
    void conflictBecomesStockUnavailable() {
        server.expect(requestTo("http://inventory/api/v1/reservations"))
                .andRespond(withStatus(HttpStatus.CONFLICT).body("{\"title\":\"Insufficient stock\"}"));

        assertThatThrownBy(() -> client.reserve("k", List.of(new InventoryClient.Item("APL-1", 1)), "key-00000002"))
                .isInstanceOf(InventoryClient.StockUnavailableException.class)
                .hasMessageContaining("Insufficient stock");
    }

    @Test
    void serverErrorBecomesInventoryUnavailable() {
        server.expect(requestTo("http://inventory/api/v1/reservations")).andRespond(withServerError());

        assertThatThrownBy(() -> client.reserve("k", List.of(new InventoryClient.Item("APL-1", 1)), "key-00000003"))
                .isInstanceOf(InventoryClient.InventoryUnavailableException.class);
    }
}
