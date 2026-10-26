package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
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

    /** ชื่อการกระทำ (action) ที่แสดงในหน้าแอดมิน */
    public static final Map<String, String> ACTION_LABELS = Map.ofEntries(
            Map.entry("USER_ROLE_CHANGE", "เปลี่ยน role ผู้ใช้"),
            Map.entry("USER_CREATE", "สร้างบัญชี"),
            Map.entry("USER_DELETE", "ลบบัญชี"),
            Map.entry("USER_SUSPEND", "ระงับบัญชี"),
            Map.entry("USER_UNSUSPEND", "เปิดบัญชี"),
            Map.entry("RECIPE_HIDE", "ซ่อนเมนู"),
            Map.entry("RECIPE_UNHIDE", "เปิดเมนู"),
            Map.entry("RECIPE_EDIT", "แก้ชื่อ/tag เมนู"),
            Map.entry("RECIPE_IMAGE", "เปลี่ยนรูปเมนู"),
            Map.entry("RECIPE_REVERT", "ย้อนการแก้ไขเมนู"),
            Map.entry("SETTING_UPDATE", "แก้ค่าตั้ง"),
            Map.entry("SETTING_RESET", "คืนค่าเริ่มต้น"));

    public static final Map<String, String> TARGET_LABELS = Map.of(
            TARGET_USER, "ผู้ใช้", TARGET_RECIPE, "เมนู", TARGET_SETTING, "ค่าตั้ง");

    /** หนึ่งรายการใน audit log พร้อมชื่อที่อ่านได้ (ชื่อแอดมิน / ชื่อเป้าหมาย) */
    public record Entry(long id, OffsetDateTime at, UUID adminId, String adminName, String action, String actionLabel,
                        String targetType, String targetId, String targetName, JsonNode before, JsonNode after,
                        String reason) {
        /** "ซ่อนเมนู ต้มยำกุ้ง" */
        public String summary() {
            return actionLabel + (targetName == null ? "" : " " + targetName);
        }
    }

    /** SELECT ร่วมของ audit log: ชื่อแอดมิน + ชื่อเป้าหมาย (username ของผู้ใช้ / ชื่อเมนู / key ของค่าตั้ง) */
    static final String ENTRY_SELECT = """
            SELECT l.id, l.created_at, l.admin_id, a.username AS admin_name, l.action, l.target_type, l.target_id,
                   CASE l.target_type WHEN 'USER' THEN tu.username WHEN 'RECIPE' THEN tr.menu_name ELSE l.target_id END
                       AS target_name,
                   l.before::text, l.after::text, l.reason
            FROM admin_audit_log l
            LEFT JOIN users a ON a.id = l.admin_id
            LEFT JOIN users tu ON l.target_type = 'USER' AND tu.id::text = l.target_id
            LEFT JOIN recipe tr ON l.target_type = 'RECIPE' AND tr.menu_id::text = l.target_id
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RecipePresentation presentation;

    public AdminAuditService(JdbcTemplate jdbc, ObjectMapper json, RecipePresentation presentation) {
        this.jdbc = jdbc;
        this.json = json;
        this.presentation = presentation;
    }

    /** การแก้ไขในช่วงเวลา [start, end) ใหม่สุดก่อน */
    public List<Entry> recent(OffsetDateTime start, OffsetDateTime end, int limit) {
        return jdbc.query(ENTRY_SELECT + " WHERE l.created_at >= ? AND l.created_at < ? ORDER BY l.created_at DESC, l.id DESC LIMIT ?",
                this::entry, start, end, limit);
    }

    public record AdminOption(UUID id, String username) {
    }

    public record AuditPage(List<Entry> items, int page, int size, long total, List<AdminOption> admins,
                            Map<String, String> actions, Map<String, String> types) {
    }

    public static final int MAX_PAGE_SIZE = 100;

    /**
     * หน้า /admin/audit: กรองแอดมิน (id; "script" = สคริปต์ของระบบ) / ประเภทเป้าหมาย / การกระทำ / ช่วงเวลา [start, end) — ใหม่สุดก่อน
     */
    public AuditPage search(String admin, String targetType, String action, OffsetDateTime start, OffsetDateTime end,
                            int page, int size) {
        int sz = Math.max(1, Math.min(MAX_PAGE_SIZE, size <= 0 ? 30 : size));
        int pg = Math.max(0, page);
        StringBuilder where = new StringBuilder(" WHERE l.created_at >= ? AND l.created_at < ?");
        List<Object> args = new java.util.ArrayList<>(List.of(start, end));
        if (admin != null && !admin.isBlank()) {
            if ("script".equals(admin)) {
                where.append(" AND l.admin_id IS NULL");
            } else {
                try {
                    args.add(UUID.fromString(admin.strip()));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("admin ต้องเป็น id ของแอดมิน หรือ script");
                }
                where.append(" AND l.admin_id = ?");
            }
        }
        if (targetType != null && !targetType.isBlank()) {
            if (!TARGET_LABELS.containsKey(targetType)) throw new IllegalArgumentException("type ต้องเป็น USER, RECIPE หรือ SETTING");
            where.append(" AND l.target_type = ?");
            args.add(targetType);
        }
        if (action != null && !action.isBlank()) {
            if (!ACTION_LABELS.containsKey(action)) throw new IllegalArgumentException("action ไม่ถูกต้อง");
            where.append(" AND l.action = ?");
            args.add(action);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM admin_audit_log l" + where, Long.class, args.toArray());
        List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(sz);
        pageArgs.add(pg * sz);
        List<Entry> items = jdbc.query(ENTRY_SELECT + where + " ORDER BY l.created_at DESC, l.id DESC LIMIT ? OFFSET ?",
                this::entry, pageArgs.toArray());
        List<AdminOption> admins = jdbc.query("""
                SELECT u.id, u.username FROM users u
                WHERE u.role = 'ADMIN' OR u.id IN (SELECT admin_id FROM admin_audit_log WHERE admin_id IS NOT NULL)
                ORDER BY u.username""", (rs, i) -> new AdminOption(rs.getObject(1, UUID.class), rs.getString(2)));
        return new AuditPage(items, pg, sz, total == null ? 0 : total, admins, new java.util.TreeMap<>(ACTION_LABELS),
                new java.util.TreeMap<>(TARGET_LABELS));
    }

    /** ประวัติของสิ่งหนึ่ง (เช่น เมนู) ใหม่สุดก่อน */
    public List<Entry> forTarget(String targetType, String targetId, int limit) {
        return jdbc.query(ENTRY_SELECT + " WHERE l.target_type = ? AND l.target_id = ? ORDER BY l.created_at DESC, l.id DESC LIMIT ?",
                this::entry, targetType, targetId, limit);
    }

    Entry entry(ResultSet rs, int i) throws SQLException {
        String type = rs.getString("target_type");
        String name = rs.getString("target_name");
        if (TARGET_RECIPE.equals(type) && name != null) name = presentation.shortName(UUID.fromString(rs.getString("target_id")), name);
        String action = rs.getString("action");
        return new Entry(rs.getLong("id"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("admin_id", UUID.class), rs.getString("admin_name"), action,
                ACTION_LABELS.getOrDefault(action, action), type, rs.getString("target_id"), name,
                parse(rs.getString("before")), parse(rs.getString("after")), rs.getString("reason"));
    }

    private JsonNode parse(String text) {
        if (text == null) return null;
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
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
