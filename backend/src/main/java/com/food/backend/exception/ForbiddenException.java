package com.food.backend.exception;

/** ใช้ข้อมูลของคนอื่น (เช่น spinId ที่ไม่ใช่ของตัวเอง) → 403. */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
