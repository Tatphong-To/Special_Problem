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
 * GET /api/admin/analysis — ข้อมูลในช่วง 2025-02-01..07 (ไม่มีข้อมูลจริง): คะแนนเฉลี่ย 4 ด้าน, ระดับ, หมู่ที่ขาด, แนวโน้มรายวัน;
 * ผู้ใช้ < 5 คน → "น้อยกว่า 5" ทุกตัวเลข, ไม่นับ @example.com / is_demo, ไม่มีข้อมูลรายคน
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminAnalysisTest {

    private static final String RANGE = "?from=2025-02-01&to=2025-02-07";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;

    private AdminFixtures fx;
    private Session admin;

    @BeforeEach
    void setUp() throws Exception {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmAna");
        admin = fx.admin();
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    /** score แบ่ง 4 ด้าน: beneficial = b, ด้านอื่น = (total - b) / 3 */
    private void analysis(UUID user, String date, int b, int other, String level, String missing, boolean demo) {
        int total = b + other * 3;
        jdbc.update("""
                INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, total_score,
                       score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, level, food_groups, is_demo, created_at)
                VALUES (?, ?::date, 'DONE', 3, 60, 165, 30, 'female', ?, ?, ?, ?, ?, ?, ?::jsonb, ?, (?::date + time '12:00') AT TIME ZONE 'Asia/Bangkok')""",
                user, date, total, b, other, other, other, level, "{\"missing\": " + missing + ", \"present\": []}", demo, date);
    }

    private JsonNode get(String q) throws Exception {
        return fx.call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/analysis" + q),
                admin.access(), null, 200);
    }

    @Test
    void aggregatesWithPrivacyRules() throws Exception {
        List<Session> real = new ArrayList<>();
        for (int i = 0; i < 4; i++) real.add(fx.register("example.org"));
        for (Session s : real) analysis(s.id(), "2025-02-03", 20, 15, "GOOD", "[\"vitamin\"]", false);
        Session test = fx.user();
        analysis(test.id(), "2025-02-03", 0, 0, "IMPROVE", "[\"carb\"]", false);   // @example.com — ไม่นับ

        JsonNode four = get(RANGE);
        assertThat(four.at("/people/label").asText()).isEqualTo("น้อยกว่า 5");
        assertThat(four.at("/averageTotal/value").isNull()).isTrue();
        four.get("areas").forEach(a -> assertThat(a.at("/average/value").isNull()).isTrue());
        four.get("levels").forEach(l -> assertThat(l.at("/count/value").isNull()).isTrue());
        four.get("missingGroups").forEach(g -> assertThat(g.at("/people/value").isNull()).isTrue());

        Session fifth = fx.register("example.org");
        analysis(fifth.id(), "2025-02-03", 10, 10, "FAIR", "[\"vitamin\",\"fat\"]", false);
        analysis(fifth.id(), "2025-02-03", 0, 0, "IMPROVE", "[]", true);           // สาธิต — ไม่นับ
        // วันที่ 4: 5 คนเดิม (ระดับ GOOD 5 คน)
        for (Session s : real) analysis(s.id(), "2025-02-04", 25, 20, "GOOD", "[]", false);
        analysis(fifth.id(), "2025-02-04", 25, 20, "GOOD", "[]", false);

        JsonNode o = get(RANGE);
        assertThat(o.at("/people/value").asLong()).isEqualTo(5);
        assertThat(o.at("/analyses/value").asLong()).isEqualTo(10);
        // beneficial: วันที่ 3 = 20×4 + 10, วันที่ 4 = 25×5 → (90 + 125) / 10 = 21.5
        JsonNode beneficial = o.get("areas").get(0);
        assertThat(beneficial.get("key").asText()).isEqualTo("beneficial");
        assertThat(beneficial.at("/average/value").asDouble()).isEqualTo(21.5);
        assertThat(beneficial.get("max").asInt()).isEqualTo(25);
        assertThat(o.get("areas")).hasSize(4);
        // ระดับ: GOOD 9 ผล 5 คน → แสดง; FAIR 1 คน → ซ่อน; ระดับอื่น 0 → ซ่อน
        JsonNode good = null, fair = null;
        for (JsonNode l : o.get("levels")) {
            if (l.get("key").asText().equals("GOOD")) good = l;
            if (l.get("key").asText().equals("FAIR")) fair = l;
        }
        assertThat(good.at("/count/value").asLong()).isEqualTo(9);
        assertThat(fair.at("/count/value").isNull()).isTrue();
        // หมู่ที่ขาด: vitamin 5 คน (แสดง, อันดับแรก), fat 1 คน (ซ่อน)
        assertThat(o.at("/missingGroups/0/key").asText()).isEqualTo("vitamin");
        assertThat(o.at("/missingGroups/0/people/value").asLong()).isEqualTo(5);
        assertThat(o.at("/missingGroups/0/percent").asInt()).isEqualTo(100);
        for (JsonNode g : o.get("missingGroups")) {
            if (g.get("key").asText().equals("fat")) assertThat(g.at("/people/value").isNull()).isTrue();
        }
        // แนวโน้ม: 7 วัน, วันที่ 3 และ 4 มีค่า, วันอื่นซ่อน
        assertThat(o.get("trend")).hasSize(7);
        assertThat(o.at("/trend/2/average/value").isNumber()).isTrue();
        assertThat(o.at("/trend/3/average/value").asDouble()).isEqualTo(85.0);
        assertThat(o.at("/trend/0/average/value").isNull()).isTrue();

        String body = o.toString();
        assertThat(body).doesNotContain("userId", "@", "AdmAna", "weight", "height");
    }

    @Test
    void invalidRangeIs400() throws Exception {
        fx.call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/analysis?from=2025-02-07&to=2025-02-01"),
                admin.access(), null, 400);
    }
}
