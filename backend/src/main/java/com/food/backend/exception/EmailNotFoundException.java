package com.food.backend.exception;

/** forgot-password: ไม่มีบัญชีที่ใช้อีเมลนี้ → 404 ผูกกับช่อง email. */
public class EmailNotFoundException extends RuntimeException {
    public EmailNotFoundException() {
        super("ไม่พบอีเมลนี้ในระบบ กรุณาตรวจสอบอีกครั้ง");
    }
}
