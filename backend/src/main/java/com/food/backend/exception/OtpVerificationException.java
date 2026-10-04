package com.food.backend.exception;

/** verify-otp: รหัสผิด / หมดอายุ / ผิดเกินจำนวนครั้ง / ไม่มีรหัสที่ใช้ได้ → 400. code ใช้แยกกรณีฝั่ง frontend. */
public class OtpVerificationException extends RuntimeException {

    private final String code;

    public OtpVerificationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
