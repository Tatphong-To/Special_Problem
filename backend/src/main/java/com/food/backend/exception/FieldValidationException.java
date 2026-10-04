package com.food.backend.exception;

import java.util.Map;

/** validation ที่ตรวจในโค้ด (ไม่ใช่ annotation) → 400 VALIDATION_FAILED รูปแบบเดียวกับ @Valid. */
public class FieldValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public FieldValidationException(String field, String message) {
        super(field + " " + message);
        this.fieldErrors = Map.of(field, message);
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
