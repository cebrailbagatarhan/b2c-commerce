package com.harf29.commerce.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SearchProperties.class)
public class SearchConfiguration {
    @Bean
    HttpClient searchHttpClient(SearchProperties properties) {
        return HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(Math.max(250, properties.getConnectTimeoutMillis())))
            .build();
    }

    @Bean
    ElasticsearchHttpClient elasticsearchHttpClient(
        SearchProperties properties,
        HttpClient searchHttpClient,
        ObjectMapper objectMapper
    ) {
        return new ElasticsearchHttpClient(properties, searchHttpClient, objectMapper);
    }
}
