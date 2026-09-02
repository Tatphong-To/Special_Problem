package com.food.backend.exception;

import java.time.OffsetDateTime;

/**
 * รูปแบบ error ตอบกลับ (Phase 4.8 อาจยกเป็น RFC 9457 problem+json ทีหลัง).
 * ใช้ทั้งจาก @RestControllerAdvice และ SecurityConfig entry/denied handler.
 */
public record ErrorResponse(String error, String message, OffsetDateTime timestamp) {

    public static ErrorResponse of(String error, String message) {
        return new ErrorResponse(error, message, OffsetDateTime.now());
    }
}
