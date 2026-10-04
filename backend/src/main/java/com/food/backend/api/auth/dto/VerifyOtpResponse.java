package com.food.backend.api.auth.dto;

/** resetToken ใช้ได้ครั้งเดียวกับ POST /api/auth/reset-password ภายใน expiresInSeconds */
public record VerifyOtpResponse(String resetToken, long expiresInSeconds) {
    @Override
    public String toString() {
        return "VerifyOtpResponse[resetToken=***, expiresInSeconds=" + expiresInSeconds + "]";
    }
}
