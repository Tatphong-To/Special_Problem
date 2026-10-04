package com.food.backend.exception;

/** login: ไม่พบ user หรือ password ไม่ตรง → 401 ข้อความรวม (ไม่บอกว่าอันไหนผิด / username มีในระบบไหม). */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("username หรือรหัสผ่านไม่ถูกต้อง");
    }
}
