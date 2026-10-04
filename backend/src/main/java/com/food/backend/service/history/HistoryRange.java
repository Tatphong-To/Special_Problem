package com.food.backend.service.history;

import com.food.backend.exception.FieldValidationException;

import java.time.LocalDate;

/** ช่วงเวลาของหน้าประวัติ (?range=) — นับเป็นวันตามเวลาไทย รวมวันนี้ */
public enum HistoryRange {
    TODAY("today", "วันนี้", 1),
    LAST_7_DAYS("7d", "7 วันล่าสุด", 7),
    LAST_30_DAYS("30d", "30 วันล่าสุด", 30),
    ALL("all", "ทั้งหมด", 0);

    public static final HistoryRange DEFAULT = LAST_7_DAYS;

    private final String code;
    private final String label;
    private final int days;

    HistoryRange(String code, String label, int days) {
        this.code = code;
        this.label = label;
        this.days = days;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** วันแรกของช่วง (รวม) — ALL → null (ไม่จำกัด) */
    public LocalDate from(LocalDate today) {
        return days == 0 ? null : today.minusDays(days - 1L);
    }

    /** null/ว่าง → ค่าเริ่มต้น 7 วัน; ค่าที่ไม่รู้จัก → 400 */
    public static HistoryRange parse(String code) {
        if (code == null || code.isBlank()) return DEFAULT;
        for (HistoryRange r : values()) {
            if (r.code.equals(code.strip())) return r;
        }
        throw new FieldValidationException("range", "ช่วงเวลาต้องเป็น today, 7d, 30d หรือ all");
    }
}
