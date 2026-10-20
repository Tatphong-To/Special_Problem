package com.food.backend.service.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * ช่วงวันที่ของสถิติแอดมิน (เวลาไทย, รวมทั้งสองวัน). ไม่ส่ง = 7 วันล่าสุด; from > to / เลยวันนี้ / ยาวเกิน 366 วัน → 400.
 * {@link #previous()} = ช่วงก่อนหน้าที่ยาวเท่ากัน (ติดกันพอดี) ใช้คิด % เปลี่ยนแปลง
 */
public record AdminRange(LocalDate from, LocalDate to) {

    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    public static final int MAX_DAYS = 366;
    public static final int DEFAULT_DAYS = 7;

    public static AdminRange parse(String from, String to, Clock clock) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        if ((from == null || from.isBlank()) && (to == null || to.isBlank())) {
            return new AdminRange(today.minusDays(DEFAULT_DAYS - 1L), today);
        }
        LocalDate f = date(from, "from");
        LocalDate t = date(to, "to");
        if (f.isAfter(t)) throw new IllegalArgumentException("from ต้องไม่อยู่หลัง to");
        if (t.isAfter(today)) throw new IllegalArgumentException("to ต้องไม่เกินวันนี้");
        if (ChronoUnit.DAYS.between(f, t) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("ช่วงวันที่ยาวได้ไม่เกิน " + MAX_DAYS + " วัน");
        }
        return new AdminRange(f, t);
    }

    private static LocalDate date(String s, String name) {
        if (s == null || s.isBlank()) throw new IllegalArgumentException(name + " ต้องระบุคู่กับอีกค่า (YYYY-MM-DD)");
        try {
            return LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + " ต้องเป็นวันที่รูปแบบ YYYY-MM-DD");
        }
    }

    public int days() {
        return (int) ChronoUnit.DAYS.between(from, to) + 1;
    }

    public AdminRange previous() {
        return new AdminRange(from.minusDays(days()), from.minusDays(1));
    }

    /** เวลาเริ่ม (รวม) — เที่ยงคืนวันแรกเวลาไทย */
    public OffsetDateTime start() {
        return from.atStartOfDay(ZONE).toOffsetDateTime();
    }

    /** เวลาสิ้นสุด (ไม่รวม) — เที่ยงคืนหลังวันสุดท้าย */
    public OffsetDateTime end() {
        return to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();
    }
}
