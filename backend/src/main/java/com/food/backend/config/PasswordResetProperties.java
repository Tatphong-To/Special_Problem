package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.password-reset.*` — ลืมรหัสผ่านแบบ OTP. เวลาเป็นวินาที.
 * ipMaxRequests / ipWindow = rate limit ของ POST /api/auth/forgot-password ต่อ IP
 * (กันไล่ยิงเช็กว่าอีเมลไหนมีบัญชี เพราะอีเมลที่ไม่มีในระบบตอบ 404).
 */
@ConfigurationProperties(prefix = "app.password-reset")
public record PasswordResetProperties(
        long otpTtl,
        int otpMaxAttempts,
        long resendCooldown,
        int maxRequestsPerHour,
        long resetTokenTtl,
        int ipMaxRequests,
        long ipWindow
) {
}
