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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * GET /api/admin/overview — ข้อมูลทดสอบอยู่ในช่วง 2025-01-01..07 (ก่อนระบบเปิดใช้ ไม่มีข้อมูลจริง) จึงตรวจตัวเลขได้ตรง:
 * นับเฉพาะ @example.org (บัญชีทดสอบ @example.com และผลวิเคราะห์ is_demo ไม่นับ), น้อยกว่า 5 คน → "น้อยกว่า 5", ไม่มีข้อมูลรายคน
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminOverviewTest {

    private static final String RANGE = "?from=2025-01-01&to=2025-01-07";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;

    private AdminFixtures fx;
    private Session admin;

    @BeforeEach
    void setUp() throws Exception {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmOv");
        admin = fx.admin();
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    private JsonNode overview(String query) throws Exception {
        return fx.call(get("/api/admin/overview" + query), admin.access(), null, 200);
    }

    /** ผลวิเคราะห์ DONE วันที่ 2025-01-03 (created_at ในช่วงเดียวกัน) */
    private void analysis(UUID user, int score, boolean demo) {
        jdbc.update("""
                INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender,
                                             total_score, is_demo, created_at, finished_at)
                VALUES (?, DATE '2025-01-03', 'DONE', 3, 60, 165, 30, 'female', ?, ?,
                        TIMESTAMPTZ '2025-01-03 12:00+07', TIMESTAMPTZ '2025-01-03 12:01+07')""", user, score, demo);
    }

    private void spin(UUID user) {
        UUID recipe = jdbc.queryForObject("SELECT menu_id FROM recipe ORDER BY menu_id LIMIT 1", UUID.class);
        jdbc.update("INSERT INTO random_spin_history (user_id, recipe_id, created_at) VALUES (?, ?, TIMESTAMPTZ '2025-01-04 09:00+07')",
                user, recipe);
    }

    @Test
    void countsOnlyRealAccountsAndHidesGroupsBelowFive() throws Exception {
        List<Session> real = new ArrayList<>();
        for (int i = 0; i < 4; i++) real.add(fx.register("example.org"));
        List<Session> test = new ArrayList<>();
        for (int i = 0; i < 3; i++) test.add(fx.user());           // @example.com — ไม่นับ
        for (Session s : real) { analysis(s.id(), 80, false); spin(s.id()); }
        for (Session s : test) { analysis(s.id(), 0, false); spin(s.id()); }

        JsonNode o = overview(RANGE);
        // ตัวนับการใช้งาน = ตัวเลขจริงแม้มีแค่ 4 คน (ไม่นับ @example.com); คะแนนเฉลี่ยยังใช้กติกา "น้อยกว่า 5"
        assertThat(o.at("/cards/analyses/value/value").asLong()).isEqualTo(4);
        assertThat(o.at("/cards/recommendations/value/value").asLong()).isEqualTo(4);
        assertThat(o.at("/cards/averageScore/value/value").isNull()).isTrue();
        assertThat(o.at("/cards/averageScore/value/label").asText()).isEqualTo("น้อยกว่า 5");
        // ช่วงก่อน (2024-12-25..31) เป็น 0 → "ใหม่" แทน %
        assertThat(o.at("/cards/analyses/previous/value").asLong()).isZero();
        assertThat(o.at("/cards/analyses/changePercent").isNull()).isTrue();
        assertThat(o.at("/cards/analyses/isNew").asBoolean()).isTrue();
        assertThat(o.at("/cards/averageScore/isNew").asBoolean()).isFalse();

        Session fifth = fx.register("example.org");
        analysis(fifth.id(), 70, false);
        analysis(fifth.id(), 5, true);                               // ผลสาธิต — ไม่นับ
        spin(fifth.id());
        o = overview(RANGE);
        assertThat(o.at("/cards/analyses/value/value").asLong()).isEqualTo(5);
        assertThat(o.at("/cards/recommendations/value/value").asLong()).isEqualTo(5);
        assertThat(o.at("/cards/averageScore/value/value").asDouble()).isEqualTo(78.0);   // (80*4 + 70) / 5
        assertThat(o.get("trend")).hasSize(7);
        assertThat(o.at("/trend/2/analyses/value").asLong()).isEqualTo(5);                 // 2025-01-03
        assertThat(o.at("/trend/3/recommendations/value").asLong()).isEqualTo(5);          // 2025-01-04
        assertThat(o.at("/trend/0/analyses/value").asLong()).isZero();                     // วันที่ไม่มี = 0 (ไม่ซ่อน)
        assertThat(o.at("/trend/2/newUsers/value").asLong()).isZero();

        // ผู้ใช้ทั้งหมด = บัญชีจริงทั้งระบบ (ไม่นับ @example.com) ณ สิ้นช่วง — ตัวเลขจริงเสมอ; ช่วงนี้ยังไม่มีใครสมัคร
        assertThat(o.at("/cards/users/value/value").asLong()).isZero();
        assertThat(o.at("/cards/users/changePercent").asDouble()).isZero();               // 0 → 0 = 0%
        JsonNode now = overview("");
        Long realNow = jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE email IS NULL OR lower(email) NOT LIKE '%@example.com'", Long.class);
        assertThat(now.at("/cards/users/value/value").asLong()).isEqualTo(realNow);
    }

    @Test
    void responseHasNoPersonalData() throws Exception {
        for (int i = 0; i < 5; i++) analysis(fx.register("example.org").id(), 60, false);
        String body = json.writeValueAsString(overview(RANGE)) + json.writeValueAsString(overview(""));
        assertThat(body).doesNotContain("@example", "passwordHash", "password_hash", "weightKg", "heightCm",
                "allergies", "\"bmi\"", "userId", "AdmOv");
    }

    @Test
    void genderAndAgeIncludeUnknownAndHideSmallGroups() throws Exception {
        JsonNode o = overview("");
        List<String> genders = new ArrayList<>();
        o.get("gender").forEach(g -> genders.add(g.get("key").asText()));
        assertThat(genders).containsExactly("female", "male", "other", "unknown");
        List<String> ages = new ArrayList<>();
        o.get("age").forEach(g -> ages.add(g.get("key").asText()));
        assertThat(ages).contains("unknown", "18-25", "56+");
        for (String part : new String[]{"gender", "age"}) {
            o.get(part).forEach(g -> {
                if (!g.at("/count/value").isNull()) assertThat(g.at("/count/value").asLong()).isGreaterThanOrEqualTo(5);
            });
        }
    }

    @Test
    void previousPeriodHasSameLength() throws Exception {
        JsonNode o = overview(RANGE);
        assertThat(o.get("previousFrom").asText()).isEqualTo("2024-12-25");
        assertThat(o.get("previousTo").asText()).isEqualTo("2024-12-31");
        assertThat(o.at("/dataStatus/totalMenus").asLong()).isPositive();
    }

    @Test
    void invalidRangeIs400() throws Exception {
        fx.call(get("/api/admin/overview?from=2025-01-07&to=2025-01-01"), admin.access(), null, 400);
        fx.call(get("/api/admin/overview?from=2020-01-01&to=2025-01-01"), admin.access(), null, 400);
        fx.call(get("/api/admin/overview?from=bad&to=2025-01-01"), admin.access(), null, 400);
        fx.call(get("/api/admin/overview?from=2025-01-01"), admin.access(), null, 400);
        fx.call(get("/api/admin/overview?from=2025-01-01&to=2999-01-01"), admin.access(), null, 400);
    }
}
