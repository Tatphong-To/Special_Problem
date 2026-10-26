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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * role REVIEWER (V22): GET /api/admin/** ได้เหมือน ADMIN (กติกาความเป็นส่วนตัวเดิม), คำขอแก้ไขทุกตัวตอบ 403 และไม่มีอะไรเปลี่ยน.
 * endpoint อ่านจาก RequestMappingHandlerMapping — เพิ่ม endpoint แก้ไขใหม่ภายหลังก็ถูกตรวจอัตโนมัติ
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class ReviewerAccessTest {

    /** คีย์ที่ห้ามมีใน response ของหน้าแอดมิน (รหัสผ่าน / ข้อมูลสุขภาพรายคน) */
    private static final Set<String> PRIVATE_KEYS = Set.of("password", "passwordHash", "weightKg", "heightCm", "allergies",
            "age", "gender", "bmi");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    private AdminFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new AdminFixtures(mvc, json, jdbc, access, "RevAcc");
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    @Test
    void everyWriteEndpointIsForbiddenAndChangesNothing() throws Exception {
        Session reviewer = reviewer();
        Session victim = fx.user();
        String menu = jdbc.queryForObject("SELECT menu_id::text FROM recipe ORDER BY menu_id LIMIT 1", String.class);
        long auditBefore = auditCount();
        String settingsBefore = jdbc.queryForObject("SELECT coalesce(string_agg(key || '=' || value::text, ',' ORDER BY key), '') FROM app_setting", String.class);

        List<String> writes = endpoints(false);
        assertThat(writes).as("endpoint แก้ไขของแอดมิน").hasSizeGreaterThanOrEqualTo(8);
        for (String w : writes) {
            String[] mp = w.split(" ", 2);
            String path = mp[1].replace("{id}", mp[1].contains("/menus/") ? menu : victim.id().toString());
            var req = MockMvcRequestBuilders.request(HttpMethod.valueOf(mp[0]), path);
            fx.call(req, reviewer.access(), Map.of("reason", "reviewer test", "action", "suspend", "role", "ADMIN"), 403);
        }
        assertThat(auditCount()).as("ไม่มีการแก้ไขใด ๆ ถูกบันทึก").isEqualTo(auditBefore);
        assertThat(jdbc.queryForMap("SELECT role, suspended_at FROM users WHERE id = ?", victim.id()))
                .containsEntry("role", "USER").containsEntry("suspended_at", null);
        assertThat(jdbc.queryForObject("SELECT coalesce(string_agg(key || '=' || value::text, ',' ORDER BY key), '') FROM app_setting",
                String.class)).isEqualTo(settingsBefore);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, reviewer.id())).isEqualTo("REVIEWER");
    }

    @Test
    void seesEveryAdminPageLikeAnAdminWithoutPrivateData() throws Exception {
        Session reviewer = reviewer();
        Session admin = fx.admin();
        String menu = jdbc.queryForObject("SELECT menu_id::text FROM recipe ORDER BY menu_id LIMIT 1", String.class);
        List<String> reads = endpoints(true);
        assertThat(reads).contains("GET /api/admin/me", "GET /api/admin/users", "GET /api/admin/settings", "GET /api/admin/menus/{id}");
        for (String r : reads) {
            String path = r.substring(4).replace("{id}", menu);
            JsonNode body = fx.call(get(path), reviewer.access(), null, 200);
            fx.call(get(path), admin.access(), null, 200);
            assertThat(privateKeys(body, new TreeSet<>())).as(path + " ไม่มีข้อมูลส่วนตัว").isEmpty();
        }
        JsonNode overview = fx.call(get("/api/admin/overview"), reviewer.access(), null, 200);
        assertThat(overview.get("gender").isArray() && overview.get("age").isArray()).as("เพศ/อายุเป็นกลุ่มสรุปเท่านั้น").isTrue();
        JsonNode me = fx.call(get("/api/admin/me"), reviewer.access(), null, 200);
        assertThat(me.get("role").asText()).isEqualTo("REVIEWER");

        // รายชื่อผู้ใช้: อีเมลปิดบางส่วนเหมือนที่แอดมินเห็น
        JsonNode rows = fx.call(get("/api/admin/users").param("q", reviewer.username()), reviewer.access(), null, 200).get("items");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("email").asText()).contains("***").doesNotContain(reviewer.username().toLowerCase());
        JsonNode asAdmin = fx.call(get("/api/admin/users").param("q", reviewer.username()), admin.access(), null, 200).get("items");
        assertThat(rows.get(0).get("email")).isEqualTo(asAdmin.get(0).get("email"));
    }

    @Test
    void adminCanSwitchUserToReviewerAndBack() throws Exception {
        Session admin = fx.admin();
        Session s = fx.user();
        JsonNode row = fx.call(put("/api/admin/users/" + s.id() + "/role"), admin.access(),
                Map.of("role", "reviewer", "reason", "ผู้ประเมินระบบ"), 200);
        assertThat(row.get("role").asText()).isEqualTo("REVIEWER");
        fx.call(get("/api/admin/overview"), s.access(), null, 200);
        fx.call(put("/api/admin/settings"), s.access(), Map.of("values", Map.of(), "reason", "x"), 403);
        fx.call(get("/api/admin/users").param("role", "REVIEWER"), admin.access(), null, 200);

        // REVIEWER → USER ไม่เกี่ยวกับจำนวนแอดมิน; ผู้ใช้ทั่วไปเข้าหน้าแอดมินไม่ได้อีก
        fx.call(put("/api/admin/users/" + s.id() + "/role"), admin.access(), Map.of("role", "USER", "reason", "ประเมินเสร็จ"), 200);
        fx.call(get("/api/admin/overview"), s.access(), null, 403);
        JsonNode bad = fx.call(put("/api/admin/users/" + s.id() + "/role"), admin.access(), Map.of("role", "OWNER", "reason", "x"), 400);
        assertThat(bad.get("fieldErrors").get("role").asText()).contains("REVIEWER");
    }

    private Session reviewer() throws Exception {
        Session s = fx.user();
        fx.setRole(s.id(), "REVIEWER");
        return s;
    }

    private long auditCount() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM admin_audit_log", Long.class);
        return n == null ? 0 : n;
    }

    /** "METHOD /path" ของ /api/admin/** — read = GET เท่านั้น, ไม่ใช่ read = method อื่นทั้งหมด */
    private List<String> endpoints(boolean read) {
        List<String> out = new ArrayList<>();
        for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
            for (String p : info.getPatternValues()) {
                if (!p.startsWith("/api/admin")) continue;
                for (RequestMethod m : info.getMethodsCondition().getMethods()) {
                    if ((m == RequestMethod.GET) == read) out.add(m.name() + " " + p);
                }
            }
        }
        out.sort(null);
        return out;
    }

    private static Set<String> privateKeys(JsonNode n, Set<String> found) {
        if (n == null) return found;
        if (n.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext(); ) {
                var e = it.next();
                // ค่าเดี่ยว = ข้อมูลรายคน; รายการกลุ่มสรุป (overview.gender / age = Slice[] ตามกติกา "น้อยกว่า 5") ไม่ใช่ข้อมูลส่วนตัว
                if (PRIVATE_KEYS.contains(e.getKey()) && e.getValue().isValueNode()) found.add(e.getKey());
                privateKeys(e.getValue(), found);
            }
        } else if (n.isArray()) {
            n.forEach(c -> privateKeys(c, found));
        }
        return found;
    }
}
