package com.devlab.orders.config;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Type-safe configuration, bound from application.yaml / environment variables:
 *   inventory.base-url       <- env INVENTORY_BASE_URL
 *   inventory.connect-timeout
 *   inventory.read-timeout
 *
 * A Java record is an immutable data carrier: constructor, getters, equals/hashCode,
 * toString are generated. @Validated makes startup FAIL if base-url is missing.
 *
 * WHY timeouts? A remote call without a timeout can hang a thread forever.
 * Under load, all threads hang and the whole service dies. Always set them.
 */
@Validated
@ConfigurationProperties(prefix = "inventory")
public record InventoryProperties(
        @NotNull URI baseUrl,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout) {
}
