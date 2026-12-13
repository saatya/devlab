package com.devlab.orders.config;

import java.net.http.HttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * @Configuration classes declare beans with @Bean methods. Use this when you need to
 * build an object yourself (third-party class, custom settings) instead of @Component.
 */
@Configuration(proxyBeanMethods = false)
public class HttpClientConfig {

    @Bean
    RestClient inventoryRestClient(InventoryProperties props) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdkClient);
        factory.setReadTimeout(props.readTimeout());

        return RestClient.builder()
                .baseUrl(props.baseUrl().toString())
                .requestFactory(factory)
                .build();
    }
}
