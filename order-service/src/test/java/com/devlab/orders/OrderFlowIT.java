package com.devlab.orders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devlab.orders.inventory.InventoryClient;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * INTEGRATION test (name ends in IT -> run by failsafe during `mvn verify`).
 * Starts the WHOLE app against a REAL Postgres in Docker (Testcontainers), runs the
 * real Flyway migrations and real JPA. Only the remote inventory call is mocked.
 * @ServiceConnection wires the container's URL/user/password into Spring automatically.
 * Needs Docker on the machine running the build.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OrderFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @MockitoBean InventoryClient inventory;

    @Test
    void placeThenCancelOrder() throws Exception {
        when(inventory.reserve(anyString(), any(), anyString())).thenReturn(new InventoryClient.Reservation(11L,
                List.of(new InventoryClient.ReservedLine("APL-1", 2, new BigDecimal("1.50")))));

        String location = mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "it-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"cust-it\",\"items\":[{\"sku\":\"APL-1\",\"quantity\":2}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.lines.length()").value(1));

        mvc.perform(post(location + "/cancel")).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(post(location + "/cancel")).andExpect(status().isConflict()); // state machine
        verify(inventory).release(11L);

        mvc.perform(get("/api/v1/orders").param("customerId", "cust-it"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void actuatorHealthAndPrometheusAreExposed() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());
    }
}
