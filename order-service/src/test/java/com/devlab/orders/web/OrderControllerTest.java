package com.devlab.orders.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devlab.orders.domain.Order;
import com.devlab.orders.domain.OrderLine;
import com.devlab.orders.inventory.InventoryClient;
import com.devlab.orders.service.OrderService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * "Slice" test: starts ONLY the web layer (controller, JSON, validation, exception handler).
 * The service is replaced by a Mockito mock via @MockitoBean.
 * (Spring Boot 4 moved @WebMvcTest to org.springframework.boot.webmvc.test.autoconfigure.)
 */
@WebMvcTest(OrderController.class)
class OrderControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean OrderService service;

    private static final String VALID_BODY = """
            {"customerId":"cust-1","items":[{"sku":"APL-1","quantity":2}]}
            """;

    private Order order() {
        return Order.confirmed("cust-1", "key-00000001", 3L,
                List.of(new OrderLine("APL-1", 2, new BigDecimal("1.50"))));
    }

    @Test
    void createReturns201WithLocation() throws Exception {
        when(service.placeOrder(any(), eq("key-00000001")))
                .thenReturn(new OrderService.PlaceOrderResult(order(), true));

        mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "key-00000001")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.total").value(3.00))
                .andExpect(jsonPath("$.lines[0].sku").value("APL-1"));
    }

    @Test
    void replayReturns200() throws Exception {
        when(service.placeOrder(any(), any())).thenReturn(new OrderService.PlaceOrderResult(order(), false));

        mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "key-00000001")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk());
    }

    @Test
    void invalidBodyIs400ProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "key-00000001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"\",\"items\":[{\"sku\":\"bad sku\",\"quantity\":0}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", "application/problem+json"));
    }

    @Test
    void stockUnavailableIs409() throws Exception {
        when(service.placeOrder(any(), any())).thenThrow(new InventoryClient.StockUnavailableException("short"));

        mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "key-00000001")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.inventory").value("short"));
    }

    @Test
    void inventoryDownIs503() throws Exception {
        when(service.placeOrder(any(), any()))
                .thenThrow(new InventoryClient.InventoryUnavailableException("down", null));

        mvc.perform(post("/api/v1/orders").header("Idempotency-Key", "key-00000001")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void unknownOrderIs404() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.getOrder(id)).thenThrow(new OrderService.OrderNotFoundException(id));

        mvc.perform(get("/api/v1/orders/{id}", id)).andExpect(status().isNotFound());
    }
}
