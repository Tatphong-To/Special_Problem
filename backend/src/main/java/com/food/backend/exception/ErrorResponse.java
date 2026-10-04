package com.food.backend.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * รูปแบบ error ตอบกลับ (Phase 4.8 อาจยกเป็น RFC 9457 problem+json ทีหลัง).
 * ใช้ทั้งจาก @RestControllerAdvice และ SecurityConfig entry/denied handler.
 * fieldErrors = error รายช่อง {field: ข้อความ}; retryAfterSeconds = เฉพาะ 429 — null = ไม่ส่ง.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(String error, String message, Map<String, String> fieldErrors,
                            Long retryAfterSeconds, OffsetDateTime timestamp) {

    public static ErrorResponse of(String error, String message) {
        return new ErrorResponse(error, message, null, null, OffsetDateTime.now());
    }

    public static ErrorResponse of(String error, String message, Map<String, String> fieldErrors) {
        return new ErrorResponse(error, message, fieldErrors, null, OffsetDateTime.now());
    }

    public static ErrorResponse retryAfter(String error, String message, long retryAfterSeconds) {
        return new ErrorResponse(error, message, null, retryAfterSeconds, OffsetDateTime.now());
    }
}
