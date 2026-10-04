package com.food.backend.exception;

import java.time.OffsetDateTime;

/** กดสุ่มครบโควตาของวันแล้ว → 429 {code: "DAILY_SPIN_LIMIT", remaining: 0, resetsAt}. */
public class DailySpinLimitException extends RuntimeException {

    private final OffsetDateTime resetsAt;

    public DailySpinLimitException(OffsetDateTime resetsAt) {
        super("วันนี้ใช้ครบแล้ว กลับมาใหม่พรุ่งนี้นะ");
        this.resetsAt = resetsAt;
    }

    public OffsetDateTime getResetsAt() {
        return resetsAt;
    }
}
