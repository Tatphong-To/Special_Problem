package com.food.backend.api.auth.dto;

/** ผลลัพธ์ของ register / login / refresh. expiresIn = อายุ access token (วินาที). */
public record TokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn
) {
    public static TokenResponse bearer(String accessToken, String refreshToken, long expiresIn) {
        return new TokenResponse(accessToken, refreshToken, "Bearer", expiresIn);
    }
}
