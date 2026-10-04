package com.food.backend.api.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.support.MutableClock;
import com.food.backend.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * GET /api/users/me/dashboard (DB จริง, Clock ตั้งเวลาได้). เวลาทดสอบ = 2026-10-04 00:30 เวลาไทย.
 * ผู้ใช้ทดสอบขึ้นต้นด้วย "Dash" ลบหลังแต่ละเทสต์ (eating_analysis ลบตาม CASCADE)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(MutableClock.Config.class)
class DashboardControllerTest {

    private static final String PW = "Ab1234!56";
    private static final Instant NOW = Instant.parse("2026-10-03T17:30:00Z");
    private static final LocalDate TODAY_TH = LocalDate.of(2026, 10, 4);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;

    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void fixClock() {
        clock.set(NOW);
    }

    @AfterEach
    void cleanup() {
        clock.reset();
        TestUsers.delete(jdbc, created);          // + ตัวนับโควตา/OTP ที่ไม่มี FK
        TestUsers.sweep(jdbc, "Dash");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    record Session(String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Dash" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        return new Session(res.get("accessToken").asText(), jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u));
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private JsonNode dashboard(Session s, String range) throws Exception {
        var req = get("/api/users/me/dashboard");
        if (range != null) req.param("range", range);
        return call(req, s.access(), null, 200);
    }

    /** ผลวิเคราะห์ที่เสร็จแล้ว + เมนู (แต่ละเมนู = รายการ key หมู่) */
    private UUID analysis(Session s, LocalDate day, int minute, int total, String level, String status, List<String> present,
                          List<List<String>> meals) throws Exception {
        UUID id = UUID.randomUUID();
        OffsetDateTime at = day.atTime(12, 0).atOffset(ZoneOffset.ofHours(7)).plusMinutes(minute);
        jdbc.update("""
                INSERT INTO eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
                  bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score,
                  level, advice, advice_source, answers, created_at, finished_at)
                VALUES (?, ?, ?, ?, 3, 55, 160, 25, 'female', 21.5, 'ปกติ', ?::jsonb, 0, 0, 0, 0, ?, ?, ?, 'llm', '{}'::jsonb, ?, ?)""",
                id, s.userId(), day, status, json.writeValueAsString(Map.of("present", present, "missing", List.of())),
                total, level, "advice-" + total, at, at);
        int pos = 1;
        for (List<String> g : meals) {
            jdbc.update("""
                    INSERT INTO eating_analysis_meal (analysis_id, menu_name, meal_slot, liked_at, food_groups, position)
                    VALUES (?, 'x', 'lunch', now(), ?::jsonb, ?)""", id, json.writeValueAsString(g), pos++);
        }
        return id;
    }

    /** วันนี้ 2 ครั้ง (ใช้ครั้งหลัง), 3 วันก่อน 1 ครั้ง, 7 วันก่อน (นอกช่วง 7 วัน), FAILED วันนี้ (ไม่นับ) */
    private UUID seed(Session s) throws Exception {
        analysis(s, TODAY_TH, 0, 50, "FAIR", "DONE", List.of("protein", "carb"), List.of(List.of("protein", "carb"), List.of("protein")));
        UUID latest = analysis(s, TODAY_TH, 30, 72, "GOOD", "DONE", List.of("protein", "carb", "mineral"),
                List.of(List.of("protein", "carb"), List.of("protein", "mineral"), List.of("carb")));
        analysis(s, TODAY_TH, 45, 99, "EXCELLENT", "FAILED", List.of("protein"), List.of(List.of("protein")));
        analysis(s, TODAY_TH.minusDays(3), 0, 60, "GOOD", "DONE", List.of("protein", "carb", "mineral", "vitamin", "fat"),
                List.of(List.of("protein", "carb", "fat"), List.of("mineral", "vitamin")));
        analysis(s, TODAY_TH.minusDays(7), 0, 90, "EXCELLENT", "DONE", List.of("protein"), List.of(List.of("protein")));
        return latest;
    }

    private static Map<String, JsonNode> byKey(JsonNode nutrients) {
        Map<String, JsonNode> m = new LinkedHashMap<>();
        nutrients.forEach(n -> m.put(n.get("key").asText(), n));
        return m;
    }

    private static List<String> filled(JsonNode dots) {
        List<String> out = new ArrayList<>();
        dots.forEach(d -> { if (d.get("present").asBoolean()) out.add(d.get("key").asText()); });
        return out;
    }

    @Test
    void requiresLoginAndValidRange() throws Exception {
        call(get("/api/users/me/dashboard"), null, null, 401);
        Session s = register();
        JsonNode err = call(get("/api/users/me/dashboard").param("range", "30d"), s.access(), null, 400);
        assertThat(err.toString()).contains("range");
        assertThat(dashboard(s, null).get("range").asText()).isEqualTo("1d");   // ค่าเริ่มต้น
    }

    @Test
    void oneDayUsesLatestAnalysisOfToday() throws Exception {
        Session s = register();
        UUID latest = seed(s);
        JsonNode d = dashboard(s, "1d");
        assertThat(d.get("from").asText()).isEqualTo("2026-10-04");
        assertThat(d.get("hasAnyAnalysis").asBoolean()).isTrue();
        assertThat(d.get("daysWithData").asInt()).isEqualTo(1);
        assertThat(d.get("score").asDouble()).isEqualTo(72.0);
        assertThat(d.get("level").get("label").asText()).isEqualTo("ดี");
        assertThat(d.get("foodGroups").get("count").asDouble()).isEqualTo(3.0);
        assertThat(d.get("foodGroups").get("max").asInt()).isEqualTo(5);
        assertThat(filled(d.get("foodGroups").get("dots"))).containsExactly("protein", "carb", "mineral");
        assertThat(d.get("foodGroups").get("dots")).hasSize(5);
        assertThat(d.get("groupStatus").get("label").asText()).isEqualTo("พอใช้");
        assertThat(d.get("mealCount").asInt()).isEqualTo(3);
        Map<String, JsonNode> n = byKey(d.get("nutrients"));
        assertThat(n.keySet()).containsExactly("protein", "carb", "vitamin", "mineral", "fat");
        assertThat(n.get("protein").get("percent").asInt()).isEqualTo(67);   // 2/3
        assertThat(n.get("protein").get("detailText").asText()).isEqualTo("มีโปรตีนใน 2 จาก 3 มื้อ");
        assertThat(n.get("protein").get("status").get("label").asText()).isEqualTo("เพียงพอ");
        assertThat(n.get("mineral").get("percent").asInt()).isEqualTo(33);
        assertThat(n.get("mineral").get("status").get("label").asText()).isEqualTo("ควรเพิ่ม");
        assertThat(n.get("vitamin").get("percent").asInt()).isZero();
        assertThat(d.get("nutrientBasis").asText()).isEqualTo("food-group-share");
        assertThat(d.get("nutrientNote").asText()).contains("ยังไม่ใช่ปริมาณสารอาหารจริง");
        assertThat(d.get("latestAnalysisId").asText()).isEqualTo(latest.toString());
        assertThat(d.get("advice").asText()).isEqualTo("advice-72");
    }

    @Test
    void sevenDaysAveragesLatestPerDayAndMatchesHistory() throws Exception {
        Session s = register();
        UUID latest = seed(s);
        JsonNode d = dashboard(s, "7d");
        assertThat(d.get("from").asText()).isEqualTo("2026-09-28");
        assertThat(d.get("daysWithData").asInt()).isEqualTo(2);
        assertThat(d.get("score").asDouble()).isEqualTo(66.0);                 // (72 + 60) / 2
        assertThat(d.get("foodGroups").get("count").asDouble()).isEqualTo(4.0); // (3 + 5) / 2
        assertThat(filled(d.get("foodGroups").get("dots"))).containsExactly("protein", "carb", "mineral", "vitamin");
        assertThat(d.get("groupStatus").get("label").asText()).isEqualTo("พอใช้");
        assertThat(d.get("mealCount").asInt()).isEqualTo(5);
        Map<String, JsonNode> n = byKey(d.get("nutrients"));
        assertThat(n.get("protein").get("percent").asInt()).isEqualTo(60);     // 3/5
        assertThat(n.get("protein").get("status").get("label").asText()).isEqualTo("เพียงพอ");
        assertThat(n.get("mineral").get("percent").asInt()).isEqualTo(40);     // 2/5
        assertThat(n.get("vitamin").get("percent").asInt()).isEqualTo(20);
        assertThat(n.get("fat").get("detailText").asText()).isEqualTo("มีไขมันใน 1 จาก 5 มื้อ");
        assertThat(d.get("latestAnalysisId").asText()).isEqualTo(latest.toString());

        // ตรงกับหน้าประวัติในช่วงเดียวกัน
        JsonNode h = call(get("/api/users/me/history/summary").param("range", "7d"), s.access(), null, 200);
        assertThat(h.get("avgScore").asDouble()).isEqualTo(d.get("score").asDouble());
        assertThat(h.get("avgMealsPerDay").asDouble() * d.get("daysWithData").asInt()).isEqualTo(d.get("mealCount").asDouble());
        JsonNode h1 = call(get("/api/users/me/history/summary").param("range", "today"), s.access(), null, 200);
        assertThat(h1.get("avgScore").asDouble()).isEqualTo(dashboard(s, "1d").get("score").asDouble());
    }

    @Test
    void noDataGivesNullsAndUsersAreIsolated() throws Exception {
        Session a = register();
        Session b = register();
        seed(a);
        JsonNode empty = dashboard(b, "7d");
        assertThat(empty.get("hasAnyAnalysis").asBoolean()).isFalse();
        assertThat(empty.get("score").isNull()).isTrue();
        assertThat(empty.get("level").isNull()).isTrue();
        assertThat(empty.get("foodGroups").isNull()).isTrue();
        assertThat(empty.get("mealCount").isNull()).isTrue();
        assertThat(empty.get("nutrients")).isEmpty();
        assertThat(empty.get("latestAnalysisId").isNull()).isTrue();
        assertThat(empty.get("advice").isNull()).isTrue();

        // มีผลวิเคราะห์ แต่ไม่อยู่ในช่วง
        Session c = register();
        analysis(c, TODAY_TH.minusDays(10), 0, 80, "EXCELLENT", "DONE", List.of("protein"), List.of(List.of("protein")));
        JsonNode outOfRange = dashboard(c, "7d");
        assertThat(outOfRange.get("hasAnyAnalysis").asBoolean()).isTrue();
        assertThat(outOfRange.get("daysWithData").asInt()).isZero();
        assertThat(outOfRange.get("score").isNull()).isTrue();
    }

    @Test
    void oneDayCutsAtBangkokMidnight() throws Exception {
        Session s = register();
        analysis(s, TODAY_TH.minusDays(1), 0, 64, "GOOD", "DONE", List.of("protein"), List.of(List.of("protein")));
        assertThat(dashboard(s, "1d").get("score").isNull()).isTrue();      // 00:30 ไทย = วันใหม่แล้ว
        clock.set(Instant.parse("2026-10-03T16:59:00Z"));                    // 23:59 ไทยของเมื่อวาน
        assertThat(dashboard(s, "1d").get("score").asDouble()).isEqualTo(64.0);
    }
}
