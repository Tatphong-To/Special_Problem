package com.food.backend.exception;

/**
 * ยิงถี่เกิน → 429 + Retry-After. code แยกกรณีให้ frontend:
 * OTP_COOLDOWN (ขอรหัสซ้ำก่อน 60 วิ), OTP_HOURLY_LIMIT (เกินโควตาต่ออีเมล), IP_RATE_LIMITED (เกินโควตาต่อ IP).
 */
public class TooManyRequestsException extends RuntimeException {

    public static final String OTP_COOLDOWN = "OTP_COOLDOWN";
    public static final String OTP_HOURLY_LIMIT = "OTP_HOURLY_LIMIT";
    public static final String IP_RATE_LIMITED = "IP_RATE_LIMITED";

    private final String code;
    private final long retryAfterSeconds;

    public TooManyRequestsException(String code, String message, long retryAfterSeconds) {
        super(message);
        this.code = code;
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public String getCode() {
        return code;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
