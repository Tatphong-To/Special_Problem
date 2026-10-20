package com.food.backend.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collection;
import java.util.List;

/**
 * ลบผู้ใช้ที่เทสต์สร้าง พร้อมข้อมูลที่ไม่มี FK ไปที่ users (ตัวนับโควตา USER ของสุ่มเมนู/แชต AI, OTP ตามอีเมล, audit log ของแอดมิน) —
 * ที่เหลือ (refresh token, likes, ประวัติ, ผลวิเคราะห์ ...) ลบตาม ON DELETE CASCADE.
 * เรียกใน @AfterEach (ทำงานแม้เทสต์ล้ม) และ {@link #sweep} เก็บของที่ค้างจากรอบก่อนที่ถูก kill กลางทาง.
 */
public final class TestUsers {

    private TestUsers() {
    }

    public static void delete(JdbcTemplate jdbc, Collection<String> usernames) {
        for (String u : usernames) {
            List<String> ids = jdbc.queryForList("SELECT id::text FROM users WHERE lower(username) = lower(?)", String.class, u);
            for (String id : ids) {
                jdbc.update("DELETE FROM random_spin_usage WHERE subject_type = 'USER' AND subject_key = ?", id);
                jdbc.update("DELETE FROM ai_chat_usage WHERE subject_type = 'USER' AND subject_key = ?", id);
                // audit log ของแอดมิน (V19): ที่บัญชีนี้แก้ และที่ถูกแก้ (admin_id เป็น SET NULL — ไม่ลบตาม CASCADE)
                jdbc.update("DELETE FROM admin_audit_log WHERE admin_id = ?::uuid OR (target_type = 'USER' AND target_id = ?)", id, id);
            }
            // อีเมลที่เทสต์ใช้ (ทั้งของบัญชีและที่เคยขอ OTP) ขึ้นต้นด้วยชื่อผู้ใช้เสมอ
            jdbc.update("DELETE FROM password_reset_otp WHERE lower(email) LIKE lower(?) || '@%'", u);
            jdbc.update("DELETE FROM users WHERE lower(username) = lower(?)", u);
        }
    }

    /**
     * ลบผู้ใช้ทดสอบเก่าของคลาสนี้ที่ค้างอยู่: ชื่อ = prefix + ตัวเลข 6 หลัก และอีเมลเป็นโดเมนทดสอบ (example.com/.org) หรือไม่มีอีเมล —
     * ไม่แตะบัญชีอื่น
     */
    public static void sweep(JdbcTemplate jdbc, String prefix) {
        delete(jdbc, jdbc.queryForList("""
                SELECT username FROM users
                WHERE username ~ ('^' || ? || '[0-9]{6}$') AND (email IS NULL OR email ~* '@example\\.(com|org)$')""",
                String.class, prefix));
    }
}
