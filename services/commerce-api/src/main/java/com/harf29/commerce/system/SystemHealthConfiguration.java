package com.harf29.commerce.system;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SystemHealthProperties.class)
class SystemHealthConfiguration {}
