package com.food.backend.exception;

import java.util.Map;

/** validation ที่ตรวจในโค้ด (ไม่ใช่ annotation) → 400 VALIDATION_FAILED รูปแบบเดียวกับ @Valid. */
public class FieldValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public FieldValidationException(String field, String message) {
        super(field + " " + message);
        this.fieldErrors = Map.of(field, message);
    }

    /** หลายช่องพร้อมกัน (ลำดับตาม map ที่ส่งมา) */
    public FieldValidationException(Map<String, String> fieldErrors) {
        super(String.join("; ", fieldErrors.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList()));
        this.fieldErrors = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(fieldErrors));
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
