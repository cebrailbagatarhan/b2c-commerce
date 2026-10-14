package com.harf29.commerce.anomaly;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(CatalogAnomalyProperties.class)
public class CatalogAnomalyConfiguration {}
