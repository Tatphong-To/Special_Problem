package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `jwt.*` ใน application.yml. secret มาจาก ${JWT_SECRET} (.env) — ไม่มี default.
 * ttl เป็นวินาที.
 */
@ConfigurationProperties(prefix = "jwt")
public record JwtProperties(
        String secret,
        long accessTokenTtl,
        long refreshTokenTtl
) {
}
