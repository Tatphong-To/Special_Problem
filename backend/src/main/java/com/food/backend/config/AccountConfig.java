package com.food.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({AccountProperties.class, CloudinaryProperties.class})
public class AccountConfig {
}
