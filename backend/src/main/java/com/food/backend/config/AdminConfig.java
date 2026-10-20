package com.food.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** ระบบแอดมิน (/api/admin/**) */
@Configuration
@EnableConfigurationProperties(RecipeImageProperties.class)
public class AdminConfig {
}
