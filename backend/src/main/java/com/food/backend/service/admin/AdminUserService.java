package com.food.backend.service.admin;

import com.food.backend.domain.user.Role;
import com.food.backend.exception.AdminRuleException;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.security.UserAccessService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ผู้ใช้ (/admin/users): รายชื่อเท่าที่จำเป็น (username, อีเมลแบบปิดบางส่วน, วันที่สมัคร, ใช้งานล่าสุด, สถานะ, role) — ไม่มีรหัสผ่าน /
 * ข้อมูลสุขภาพ / ผลวิเคราะห์รายคน. ระงับ / เปิดบัญชี และเปลี่ยน role (ต้องมีเหตุผล, บันทึก audit log):
 * ระงับ = login / refresh ไม่ได้ + revoke refresh token ทั้งหมด + access token เดิมใช้ไม่ได้ทันที (UserAccessService);
 * ห้ามระงับตัวเอง, ห้ามลด role / ระงับแอดมินคนสุดท้ายที่ใช้งานได้
 */
@Service
public class AdminUserService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_REASON = 300;

    public record UserRow(UUID id, String username, String email, OffsetDateTime createdAt, OffsetDateTime lastActiveAt,
                          String status, OffsetDateTime suspendedAt, String role, boolean self) {
    }

    public record UserCounts(long all, long active, long suspended, long admins) {
    }

    public record UserPage(List<UserRow> items, int page, int size, long total, UserCounts counts) {
    }

    private final JdbcTemplate jdbc;
    private final AdminAuditService audit;
    private final UserAccessService access;

    public AdminUserService(JdbcTemplate jdbc, AdminAuditService audit, UserAccessService access) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.access = access;
    }

    /** q = username หรืออีเมล (บางส่วน, ไม่สนตัวพิมพ์); status = active | suspended; role = USER | ADMIN | REVIEWER */
    public UserPage list(UUID self, String q, String status, String role, int page, int size) {
        int sz = Math.max(1, Math.min(MAX_PAGE_SIZE, size <= 0 ? 20 : size));
        int pg = Math.max(0, page);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE true");
        if (q != null && !q.isBlank()) {
            String like = "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (u.username ILIKE ? OR u.email ILIKE ?)");
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            switch (status) {
                case "active" -> where.append(" AND u.suspended_at IS NULL");
                case "suspended" -> where.append(" AND u.suspended_at IS NOT NULL");
                default -> throw new IllegalArgumentException("status ต้องเป็น active หรือ suspended");
            }
        }
        if (role != null && !role.isBlank()) {
            where.append(" AND u.role = ?");
            args.add(parseRole(role).name());
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM users u" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(sz);
        pageArgs.add(pg * sz);
        List<UserRow> items = jdbc.query("""
                SELECT u.id, u.username, u.email, u.created_at, u.suspended_at, u.role,
                       greatest((SELECT max(t.created_at) FROM refresh_tokens t WHERE t.user_id = u.id),
                                (SELECT max(a.created_at) FROM eating_analysis a WHERE a.user_id = u.id),
                                (SELECT max(h.created_at) FROM random_spin_history h WHERE h.user_id = u.id),
                                (SELECT max(c.created_at) FROM ai_recommend_history c WHERE c.user_id = u.id),
                                (SELECT max(l.created_at) FROM user_recipe_likes l WHERE l.user_id = u.id)) AS last_active
                FROM users u""" + where + " ORDER BY u.created_at DESC, u.id LIMIT ? OFFSET ?",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    OffsetDateTime suspended = rs.getObject("suspended_at", OffsetDateTime.class);
                    return new UserRow(id, rs.getString("username"), AdminPrivacy.maskEmail(rs.getString("email")),
                            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("last_active", OffsetDateTime.class),
                            suspended == null ? "active" : "suspended", suspended, rs.getString("role"), id.equals(self));
                }, pageArgs.toArray());
        UserCounts counts = jdbc.queryForObject("""
                SELECT count(*), count(*) FILTER (WHERE suspended_at IS NULL), count(*) FILTER (WHERE suspended_at IS NOT NULL),
                       count(*) FILTER (WHERE role = 'ADMIN') FROM users""",
                (rs, i) -> new UserCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
        return new UserPage(items, pg, sz, total == null ? 0 : total, counts);
    }

    /** action = suspend | unsuspend */
    @Transactional
    public UserRow setStatus(UUID admin, UUID id, String action, String reason) {
        String why = requireReason(reason);
        lockAdmins();
        Map<String, Object> u = lockUser(id);
        boolean suspended = u.get("suspended_at") != null;
        switch (action == null ? "" : action) {
            case "suspend" -> {
                if (id.equals(admin)) throw new AdminRuleException("ระงับบัญชีของตัวเองไม่ได้");
                if (suspended) throw new IllegalArgumentException("บัญชีนี้ถูกระงับอยู่แล้ว");
                if (Role.ADMIN.name().equals(u.get("role")) && activeAdmins() <= 1) {
                    throw new AdminRuleException("ต้องมีแอดมินที่ใช้งานได้อย่างน้อย 1 คน");
                }
                jdbc.update("UPDATE users SET suspended_at = now(), updated_at = now() WHERE id = ?", id);
                // refresh token ทุกตัวใช้ไม่ได้ทันที (access token เดิมถูกปฏิเสธด้วย UserAccessService)
                jdbc.update("UPDATE refresh_tokens SET revoked = true WHERE user_id = ? AND revoked = false", id);
                audit.record(admin, "USER_SUSPEND", AdminAuditService.TARGET_USER, id.toString(),
                        Map.of("status", "active"), Map.of("status", "suspended"), why);
            }
            case "unsuspend" -> {
                if (!suspended) throw new IllegalArgumentException("บัญชีนี้ใช้งานได้อยู่แล้ว");
                jdbc.update("UPDATE users SET suspended_at = NULL, updated_at = now() WHERE id = ?", id);
                audit.record(admin, "USER_UNSUSPEND", AdminAuditService.TARGET_USER, id.toString(),
                        Map.of("status", "suspended"), Map.of("status", "active"), why);
            }
            default -> throw new FieldValidationException("action", "ต้องเป็น suspend หรือ unsuspend");
        }
        evictAfterCommit(id);
        return row(admin, id);
    }

    @Transactional
    public UserRow setRole(UUID admin, UUID id, String role, String reason) {
        String why = requireReason(reason);
        Role target = parseRole(role);
        lockAdmins();
        Map<String, Object> u = lockUser(id);
        String current = (String) u.get("role");
        if (target.name().equals(current)) throw new IllegalArgumentException("ผู้ใช้นี้เป็น " + current + " อยู่แล้ว");
        if (target == Role.ADMIN && u.get("suspended_at") != null) {
            throw new AdminRuleException("บัญชีนี้ถูกระงับอยู่ — เปิดบัญชีก่อนตั้งเป็นแอดมิน");
        }
        // ลดจาก ADMIN (เป็น USER หรือ REVIEWER) — ดูจาก role ปัจจุบัน: REVIEWER → USER ไม่เกี่ยวกับจำนวนแอดมิน
        if (Role.ADMIN.name().equals(current) && u.get("suspended_at") == null && activeAdmins() <= 1) {
            throw new AdminRuleException("ลด role แอดมินคนสุดท้ายไม่ได้ — ต้องมีแอดมินที่ใช้งานได้อย่างน้อย 1 คน");
        }
        jdbc.update("UPDATE users SET role = ?, updated_at = now() WHERE id = ?", target.name(), id);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("role", current);
        audit.record(admin, "USER_ROLE_CHANGE", AdminAuditService.TARGET_USER, id.toString(), before,
                Map.of("role", target.name()), why);
        evictAfterCommit(id);
        return row(admin, id);
    }

    // ---------- ภายใน ----------

    /** ล็อกแถวแอดมินทั้งหมด — แอดมิน 2 คนลด role กันเองพร้อมกันจนไม่เหลือใครไม่ได้ */
    private void lockAdmins() {
        jdbc.queryForList("SELECT id FROM users WHERE role = 'ADMIN' FOR UPDATE");
    }

    private long activeAdmins() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN' AND suspended_at IS NULL", Long.class);
        return n == null ? 0 : n;
    }

    private Map<String, Object> lockUser(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT role, suspended_at FROM users WHERE id = ? FOR UPDATE", id);
        if (rows.isEmpty()) throw new NotFoundException("user");
        return rows.get(0);
    }

    private UserRow row(UUID self, UUID id) {
        List<UserRow> rows = jdbc.query("""
                SELECT id, username, email, created_at, suspended_at, role FROM users WHERE id = ?""",
                (rs, i) -> {
                    OffsetDateTime s = rs.getObject("suspended_at", OffsetDateTime.class);
                    return new UserRow(id, rs.getString("username"), AdminPrivacy.maskEmail(rs.getString("email")),
                            rs.getObject("created_at", OffsetDateTime.class), null, s == null ? "active" : "suspended", s,
                            rs.getString("role"), id.equals(self));
                }, id);
        if (rows.isEmpty()) throw new NotFoundException("user");
        return rows.get(0);
    }

    private void evictAfterCommit(UUID id) {
        access.evict(id);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    access.evict(id);
                }
            });
        }
    }

    private static Role parseRole(String role) {
        try {
            return Role.valueOf(role == null ? "" : role.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException("role", "role ต้องเป็น USER, REVIEWER หรือ ADMIN");
        }
    }

    private static String requireReason(String reason) {
        String r = reason == null ? "" : reason.strip();
        if (r.isEmpty()) throw new FieldValidationException("reason", "กรุณาระบุเหตุผล");
        if (r.length() > MAX_REASON) throw new FieldValidationException("reason", "เหตุผลยาวได้ไม่เกิน " + MAX_REASON + " ตัวอักษร");
        return r;
    }
}
