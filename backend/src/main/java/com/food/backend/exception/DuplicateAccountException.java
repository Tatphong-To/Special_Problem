package com.food.backend.exception;

import java.util.Map;

/**
 * register: username และ/หรือ email มีอยู่แล้ว (ไม่สนตัวพิมพ์) → 409 พร้อม error รายช่อง
 * เช่น {username: "Username นี้ถูกใช้แล้ว", email: "อีเมลนี้ถูกใช้แล้ว"}.
 */
public class DuplicateAccountException extends RuntimeException {

    public static final String USERNAME_TAKEN = "Username นี้ถูกใช้แล้ว";
    public static final String EMAIL_TAKEN = "อีเมลนี้ถูกใช้แล้ว";

    private final Map<String, String> fieldErrors;

    public DuplicateAccountException(Map<String, String> fieldErrors) {
        super(String.join(" / ", fieldErrors.values()));
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
