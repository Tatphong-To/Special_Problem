package com.food.backend.exception;

/** reset-password: reset token ไม่พบ / ใช้แล้ว / หมดอายุ → 400. */
public class ResetTokenInvalidException extends RuntimeException {
    public ResetTokenInvalidException() {
        super("คำขอรีเซ็ตรหัสผ่านหมดอายุหรือถูกใช้ไปแล้ว กรุณาเริ่มขั้นตอนลืมรหัสผ่านใหม่อีกครั้ง");
    }
}
