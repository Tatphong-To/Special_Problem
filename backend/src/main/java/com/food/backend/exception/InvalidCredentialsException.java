package com.food.backend.exception;

/** login: ไม่พบ email หรือ password ไม่ตรง → 401 (ไม่บอกว่าอันไหนผิด). */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("invalid email or password");
    }
}
