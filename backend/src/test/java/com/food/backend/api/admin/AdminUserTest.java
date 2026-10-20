package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.support.AdminFixtures;
import com.food.backend.support.AdminFixtures.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * /api/admin/users: รายชื่อ (อีเมลปิดบางส่วน, ไม่มีข้อมูลสุขภาพ/คะแนน), ระงับ → login / refresh / token เดิมใช้ไม่ได้ทันที,
 * เปิดบัญชี, เปลี่ยน role มีผลทันที, ห้ามระงับตัวเอง / ลด role แอดมินคนสุดท้าย, audit log ครบ.
 * เทสต์ "แอดมินคนสุดท้าย" ลด role แอดมินอื่นในระบบชั่วคราวภายใน transaction ของเทสต์ (rollback ตอนจบ — บัญชีจริงไม่เปลี่ยน)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminUserTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;

    private AdminFixtures fx;
    private Session admin;

    @BeforeEach
    void setUp() throws Exception {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmUsr");
        admin = fx.admin();
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    private JsonNode login(Session s, int status) throws Exception {
        return fx.call(post("/api/auth/login"), null, Map.of("username", s.username(), "password", AdminFixtures.PW, "rememberMe", false), status);
    }

    private JsonNode status(Session target, String action, String reason, int code) throws Exception {
        return fx.call(put("/api/admin/users/" + target.id() + "/status"), admin.access(), Map.of("action", action, "reason", reason), code);
    }

    private JsonNode role(Session as, Session target, String role, int code) throws Exception {
        return fx.call(put("/api/admin/users/" + target.id() + "/role"), as.access(), Map.of("role", role, "reason", "ทดสอบ role"), code);
    }

    @Test
    void listShowsOnlyNeededFieldsWithMaskedEmail() throws Exception {
        Session u = fx.user();
        jdbc.update("UPDATE users SET weight_kg = 70, height_cm = 170, allergies = '[\"shrimp\"]'::jsonb WHERE id = ?", u.id());
        JsonNode page = fx.call(get("/api/admin/users").param("q", u.username()), admin.access(), null, 200);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode row = page.get("items").get(0);
        assertThat(row.get("username").asText()).isEqualTo(u.username());
        assertThat(row.get("email").asText()).isEqualTo(u.username().toLowerCase().substring(0, 2) + "***@example.com");
        assertThat(row.get("status").asText()).isEqualTo("active");
        assertThat(row.get("role").asText()).isEqualTo("USER");
        assertThat(row.has("createdAt")).isTrue();
        assertThat(row.has("lastActiveAt")).isTrue();
        String body = page.toString();
        assertThat(body).doesNotContain("passwordHash", "password", "weight", "height", "allergies", "shrimp", "bmi", "score",
                u.username().toLowerCase() + "@");

        // ค้นหาด้วยอีเมล (บางส่วน) + ตัวกรอง + ตัวเองถูกทำเครื่องหมาย
        assertThat(fx.call(get("/api/admin/users").param("q", u.username().toLowerCase() + "@example"), admin.access(), null, 200)
                .get("total").asLong()).isEqualTo(1);
        JsonNode admins = fx.call(get("/api/admin/users").param("role", "ADMIN").param("q", "AdmUsr"), admin.access(), null, 200);
        assertThat(admins.get("items")).allMatch(r -> r.get("role").asText().equals("ADMIN"));
        assertThat(admins.get("items")).anyMatch(r -> r.get("self").asBoolean());
        fx.call(get("/api/admin/users").param("status", "bad"), admin.access(), null, 400);
    }

    @Test
    void suspendBlocksLoginRefreshAndTokenImmediatelyThenUnsuspend() throws Exception {
        Session u = fx.user();
        JsonNode session = login(u, 200);
        String refresh = session.get("refreshToken").asText();
        fx.call(get("/api/users/me"), u.access(), null, 200);

        assertThat(status(u, "suspend", " ", 400).at("/fieldErrors/reason").asText()).isNotBlank();
        JsonNode row = status(u, "suspend", "ละเมิดเงื่อนไข", 200);
        assertThat(row.get("status").asText()).isEqualTo("suspended");

        fx.call(get("/api/users/me"), u.access(), null, 401);                       // access token เดิม
        fx.call(post("/api/auth/refresh"), null, Map.of("refreshToken", refresh), 401);
        assertThat(login(u, 403).get("error").asText()).isEqualTo("ACCOUNT_SUSPENDED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND NOT revoked", Long.class, u.id())).isZero();
        status(u, "suspend", "ซ้ำ", 400);

        status(u, "unsuspend", "ตรวจแล้ว", 200);
        login(u, 200);
        var log = jdbc.queryForList("SELECT action, reason, before->>'status' AS b, after->>'status' AS a, admin_id FROM admin_audit_log "
                + "WHERE target_type = 'USER' AND target_id = ? ORDER BY id", u.id().toString());
        assertThat(log).extracting(m -> m.get("action")).containsExactly("USER_SUSPEND", "USER_UNSUSPEND");
        assertThat(log.get(0).get("reason")).isEqualTo("ละเมิดเงื่อนไข");
        assertThat(log.get(0).get("b")).isEqualTo("active");
        assertThat(log.get(0).get("a")).isEqualTo("suspended");
        assertThat(log.get(0).get("admin_id")).isEqualTo(admin.id());
    }

    @Test
    void cannotSuspendSelf() throws Exception {
        JsonNode e = status(admin, "suspend", "ทดสอบ", 409);
        assertThat(e.get("error").asText()).isEqualTo("ADMIN_RULE");
        fx.call(get("/api/admin/me"), admin.access(), null, 200);
    }

    @Test
    void roleChangeTakesEffectImmediately() throws Exception {
        Session u = fx.user();
        fx.call(get("/api/admin/me"), u.access(), null, 403);
        assertThat(role(admin, u, "ADMIN", 200).get("role").asText()).isEqualTo("ADMIN");
        fx.call(get("/api/admin/me"), u.access(), null, 200);
        role(admin, u, "ADMIN", 400);                                    // เป็นอยู่แล้ว
        role(admin, u, "OWNER", 400);
        role(admin, u, "USER", 200);
        fx.call(get("/api/admin/me"), u.access(), null, 403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_log WHERE target_id = ? AND action = 'USER_ROLE_CHANGE'",
                Long.class, u.id().toString())).isEqualTo(2);

        Session s = fx.user();
        status(s, "suspend", "ทดสอบ", 200);
        assertThat(role(admin, s, "ADMIN", 409).get("message").asText()).contains("เปิดบัญชีก่อน");
    }

    /** ลด role แอดมินอื่นทั้งหมดใน transaction ของเทสต์ (rollback) → admin เป็นแอดมินคนเดียว */
    @Test
    @Transactional
    void lastAdminCannotBeDemotedOrSuspended() throws Exception {
        jdbc.update("UPDATE users SET role = 'USER' WHERE role = 'ADMIN' AND id <> ?", admin.id());
        jdbc.queryForList("SELECT id FROM users").forEach(r -> access.evict((java.util.UUID) r.get("id")));
        JsonNode e = role(admin, admin, "USER", 409);
        assertThat(e.get("message").asText()).contains("แอดมินคนสุดท้าย");

        // มีแอดมินคนที่สอง → ลดตัวเองได้; คนที่สองลดตัวเองไม่ได้แล้ว
        Session second = fx.user();
        role(admin, second, "ADMIN", 200);
        role(admin, admin, "USER", 200);
        fx.call(get("/api/admin/me"), admin.access(), null, 403);
        role(second, second, "USER", 409);
        // แอดมินคนสุดท้ายถูกระงับไม่ได้ (ทั้งโดยตัวเองและผ่านแอดมินคนอื่น — ไม่มีคนอื่นแล้ว)
        assertThat(fx.call(put("/api/admin/users/" + second.id() + "/status"), second.access(),
                Map.of("action", "suspend", "reason", "x"), 409).get("error").asText()).isEqualTo("ADMIN_RULE");
    }
}
