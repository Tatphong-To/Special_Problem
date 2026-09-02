package com.food.backend.exception;

/** refresh/logout: token ไม่พบ / ถูก revoke / หมดอายุ → 401. */
public class InvalidRefreshTokenException extends RuntimeException {
    public InvalidRefreshTokenException() {
        super("invalid or expired refresh token");
    }
}
