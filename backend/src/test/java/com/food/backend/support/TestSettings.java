package com.food.backend.support;

import com.food.backend.service.admin.AppSettings;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

/**
 * เทสต์ที่คาดค่าเริ่มต้นจาก application.yml (ไม่มีแถว app_setting) — DB จริงอาจมีค่าที่แอดมินตั้งไว้ (เช่น ระหว่างทดสอบ manual):
 * {@link #useDefaults} เก็บแถวเดิม (ครบทุกคอลัมน์) ลบออก แล้วโหลดค่าใหม่; {@link #restore} คืนแถวเดิมหลังเทสต์ (ค่าจริงไม่เปลี่ยน)
 */
public final class TestSettings {

    private TestSettings() {
    }

    public static List<Map<String, Object>> useDefaults(JdbcTemplate jdbc, AppSettings settings) {
        List<Map<String, Object>> before = jdbc.queryForList("SELECT key, value::text AS value, updated_by, updated_at FROM app_setting");
        jdbc.update("DELETE FROM app_setting");
        settings.reload();
        return before;
    }

    public static void restore(JdbcTemplate jdbc, AppSettings settings, List<Map<String, Object>> before) {
        jdbc.update("DELETE FROM app_setting");
        before.forEach(r -> jdbc.update("INSERT INTO app_setting (key, value, updated_by, updated_at) VALUES (?, ?::jsonb, ?, ?)",
                r.get("key"), r.get("value"), r.get("updated_by"), r.get("updated_at")));
        settings.reload();
    }
}
