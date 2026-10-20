package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * บันทึกการแก้ไขของแอดมินลง admin_audit_log (V19) — ค่าก่อน/หลังเป็น JSON (null = ไม่มี เช่น สร้างใหม่ / ลบ).
 * เรียกใน transaction เดียวกับการแก้ (MANDATORY) → แก้สำเร็จแต่ไม่มีบันทึก หรือบันทึกแต่การแก้ rollback เกิดไม่ได้.
 * ห้ามใส่รหัสผ่าน / ข้อมูลสุขภาพ / คะแนนรายคนใน before/after.
 */
@Service
public class AdminAuditService {

    /** ประเภทของสิ่งที่ถูกแก้ (target_type) */
    public static final String TARGET_USER = "USER";
    public static final String TARGET_RECIPE = "RECIPE";
    public static final String TARGET_SETTING = "SETTING";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AdminAuditService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** @param adminId null = แก้ผ่านสคริปต์ (ไม่มีแอดมินที่ login) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID adminId, String action, String targetType, String targetId,
                       Object before, Object after, String reason) {
        jdbc.update("""
                INSERT INTO admin_audit_log (admin_id, action, target_type, target_id, before, after, reason)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)""",
                adminId, action, targetType, targetId, toJson(before), toJson(after),
                reason == null || reason.isBlank() ? null : reason.strip());
    }

    private String toJson(Object value) {
        if (value == null) return null;
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("audit value is not serializable", e);
        }
    }
}
