package com.food.backend.api.auth.dto;

/**
 * ส่ง OTP สำเร็จ (อีเมลมีในระบบและส่งเมลผ่านแล้ว).
 * cooldownSeconds = ต้องรอกี่วินาทีจึงขอรหัสใหม่ได้, expiresInSeconds = อายุรหัส.
 */
public record ForgotPasswordResponse(String message, long cooldownSeconds, long expiresInSeconds) {
}
