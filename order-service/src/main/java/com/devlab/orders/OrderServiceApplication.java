package com.devlab.orders;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point.
 *
 * @SpringBootApplication = @Configuration + @EnableAutoConfiguration + @ComponentScan.
 * Component scan finds every @Component/@Service/@Repository/@RestController in this
 * package and below, creates ONE instance of each (a "bean"), and wires them together
 * through their constructors. That is Dependency Injection (DI) / Inversion of Control.
 */
@SpringBootApplication
@ConfigurationPropertiesScan // finds @ConfigurationProperties records like InventoryProperties
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
