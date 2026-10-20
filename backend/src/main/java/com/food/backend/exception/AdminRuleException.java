package com.food.backend.exception;

/** การแก้ของแอดมินขัดกฎของระบบ (ระงับตัวเอง / ลด role แอดมินคนสุดท้าย ...) → 409 ADMIN_RULE */
public class AdminRuleException extends RuntimeException {
    public AdminRuleException(String message) {
        super(message);
    }
}
