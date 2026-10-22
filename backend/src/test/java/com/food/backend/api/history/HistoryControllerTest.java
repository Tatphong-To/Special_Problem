package com.food.backend.api.history;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * /api/users/me/history/* อ่านจาก eating_analysis + ฟิลด์ใหม่ของ liked-recipes (DB จริง, Clock ตั้งเวลาได้).
 * เวลาทดสอบ = 2026-10-03T17:30Z = 2026-10-04 00:30 เวลาไทย → "วันนี้" ต้องเป็น 10-04 (ถ้าใช้ UTC จะได้ 10-03).
 * ผู้ใช้ทดสอบขึ้นต้นด้วย "Hist" และถูกลบหลังแต่ละเทสต์ (eating_analysis ลบตาม ON DELETE CASCADE)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(MutableClock.Config.class)
class HistoryControllerTest {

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
        TestUsers.sweep(jdbc, "Hist");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    // ---------------- helpers ----------------

    record Session(String username, String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Hist" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        UUID id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u);
        return new Session(u, res.get("accessToken").asText(), id);
    }

    /** การวิเคราะห์ที่เสร็จแล้ว 1 ครั้ง: วันที่, คะแนนรวม, จำนวนมื้อ, หมู่ที่มี; createdOffsetMin = ลำดับในวันเดียวกัน */
    private UUID analysis(Session s, LocalDate day, int total, int meals, String presentJson, String status, int createdOffsetMin) {
        UUID id = UUID.randomUUID();
        OffsetDateTime createdAt = day.atTime(12, 0).atOffset(java.time.ZoneOffset.ofHours(7)).plusMinutes(createdOffsetMin);
        String level = total >= 80 ? "EXCELLENT" : total >= 60 ? "GOOD" : total >= 40 ? "FAIR" : "IMPROVE";
        jdbc.update("""
                INSERT INTO eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
                  bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score,
                  level, advice, advice_source, answers, created_at, finished_at)
                VALUES (?, ?, ?, ?, 3, 55, 160, 25, 'female', 21.5, 'ปกติ',
                        ('{"present":' || ? || ',"missing":[]}')::jsonb, 0, 0, 0, 0, ?, ?, 'x', 'template', '{}'::jsonb, ?, ?)""",
                id, s.userId(), day, status, presentJson, total, level, createdAt, createdAt);
        for (int i = 1; i <= meals; i++) {
            jdbc.update("""
                    INSERT INTO eating_analysis_meal (analysis_id, menu_name, meal_slot, liked_at, food_groups, position)
                    VALUES (?, 'test', 'lunch', now(), '[]'::jsonb, ?)""", id, i);
        }
        return id;
    }

    private UUID done(Session s, LocalDate day, int total, int meals) {
        return analysis(s, day, total, meals, "[\"protein\",\"carb\"]", "DONE", 0);
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private JsonNode summary(Session s, String range) throws Exception {
        var req = get("/api/users/me/history/summary");
        if (range != null) req.param("range", range);
        return call(req, s.access(), null, 200);
    }

    // ---------------- tests ----------------

    @Test
    void requiresLogin() throws Exception {
        call(get("/api/users/me/history/summary"), null, null, 401);
        call(get("/api/users/me/history/analyses"), null, null, 401);
        call(get("/api/users/me/liked-recipes"), null, null, 401);
    }

    @Test
    void summaryUsesLatestAnalysisPerDayInBangkokDaysAndOnlyOwnData() throws Exception {
        Session a = register();
        Session b = register();
        done(a, TODAY_TH, 70, 2);                                       // วันนี้ (ไทย)
        analysis(a, TODAY_TH.minusDays(1), 40, 1, "[]", "DONE", 0);     // เมื่อวาน (= "วันนี้" ถ้าคิดแบบ UTC)
        analysis(a, TODAY_TH.minusDays(1), 80, 3, "[]", "DONE", 30);    // ล่าสุดของเมื่อวาน → ใช้ตัวนี้
        analysis(a, TODAY_TH.minusDays(1), 99, 5, "[]", "FAILED", 60);  // ไม่เสร็จ → ไม่นับ
        done(a, TODAY_TH.minusDays(6), 50, 1);                          // ขอบล่างของ 7 วัน
        done(a, TODAY_TH.minusDays(7), 30, 4);                          // นอก 7 วัน ใน 30 วัน
        done(a, TODAY_TH.minusDays(64), 90, 6);                         // เฉพาะ "ทั้งหมด"
        done(b, TODAY_TH, 10, 9);                                       // ของผู้ใช้อื่น

        JsonNode today = summary(a, "today");
        assertThat(today.get("rangeLabel").asText()).isEqualTo("วันนี้");
        assertThat(today.get("from").asText()).isEqualTo("2026-10-04");
        assertThat(today.get("avgMealsPerDay").asDouble()).isEqualTo(2.0);
        assertThat(today.get("avgScore").asDouble()).isEqualTo(70.0);
        assertThat(today.get("maxScore").asInt()).isEqualTo(100);

        JsonNode week = summary(a, "7d");
        assertThat(week.get("from").asText()).isEqualTo("2026-09-28");
        assertThat(week.get("avgMealsPerDay").asDouble()).isEqualTo(2.0);   // (2 + 3 + 1) / 3
        assertThat(week.get("avgScore").asDouble()).isEqualTo(66.7);        // (70 + 80 + 50) / 3

        JsonNode month = summary(a, "30d");
        assertThat(month.get("avgMealsPerDay").asDouble()).isEqualTo(2.5);  // (2 + 3 + 1 + 4) / 4
        assertThat(month.get("avgScore").asDouble()).isEqualTo(57.5);

        JsonNode all = summary(a, "all");
        assertThat(all.get("from").isNull()).isTrue();
        assertThat(all.get("avgMealsPerDay").asDouble()).isEqualTo(3.2);    // 16 / 5
        assertThat(all.get("avgScore").asDouble()).isEqualTo(64.0);         // 320 / 5

        assertThat(summary(a, null).get("range").asText()).isEqualTo("7d");
        assertThat(summary(b, "all").get("avgScore").asDouble()).isEqualTo(10.0);
    }

    @Test
    void todayCutsAtBangkokMidnight() throws Exception {
        Session a = register();
        done(a, TODAY_TH.minusDays(1), 60, 2);
        // 00:30 เวลาไทย: การวิเคราะห์ของเมื่อวานไม่นับเป็นวันนี้
        assertThat(summary(a, "today").get("avgScore").isNull()).isTrue();
        // 23:59 เวลาไทยของเมื่อวาน (16:59Z): ยังเป็นวันเดียวกัน
        clock.set(Instant.parse("2026-10-03T16:59:00Z"));
        JsonNode before = summary(a, "today");
        assertThat(before.get("to").asText()).isEqualTo("2026-10-03");
        assertThat(before.get("avgScore").asDouble()).isEqualTo(60.0);
    }

    @Test
    void analysesListEveryDoneAnalysisNewestFirstWithGroupsAndStatus() throws Exception {
        Session a = register();
        UUID older = analysis(a, TODAY_TH, 45, 2, "[\"protein\",\"carb\",\"fat\"]", "DONE", 0);
        UUID newer = analysis(a, TODAY_TH, 82, 3, "[\"protein\",\"carb\",\"mineral\",\"vitamin\",\"fat\"]", "DONE", 10);
        analysis(a, TODAY_TH, 0, 0, "[]", "FAILED", 20);
        JsonNode page = call(get("/api/users/me/history/analyses").param("range", "today"), a.access(), null, 200);
        assertThat(page.get("totalElements").asLong()).isEqualTo(2);
        JsonNode first = page.get("content").get(0);
        assertThat(first.get("id").asText()).isEqualTo(newer.toString());
        assertThat(first.get("recordedDate").asText()).isEqualTo("2026-10-04");
        assertThat(first.get("itemCount").asInt()).isEqualTo(3);
        assertThat(first.get("score").asDouble()).isEqualTo(82.0);
        assertThat(first.get("status").get("label").asText()).isEqualTo("ทำได้ดีมาก");
        assertThat(first.get("status").get("tone").asText()).isEqualTo("good");
        assertThat(first.get("foodGroups")).hasSize(5);
        first.get("foodGroups").forEach(g -> assertThat(g.get("present").asBoolean()).isTrue());
        JsonNode second = page.get("content").get(1);
        assertThat(second.get("id").asText()).isEqualTo(older.toString());
        assertThat(second.get("status").get("tone").asText()).isEqualTo("warn");
        assertThat(second.get("foodGroups").get(2).get("label").asText()).isEqualTo("เกลือแร่");
        assertThat(second.get("foodGroups").get(2).get("present").asBoolean()).isFalse();
    }

    @Test
    void noDataGivesNullsAndEmptyPage() throws Exception {
        Session a = register();
        for (String r : List.of("today", "7d", "30d", "all")) {
            JsonNode s = summary(a, r);
            assertThat(s.get("avgMealsPerDay").isNull()).as(r).isTrue();
            assertThat(s.get("avgScore").isNull()).as(r).isTrue();
        }
        JsonNode page = call(get("/api/users/me/history/analyses").param("range", "all"), a.access(), null, 200);
        assertThat(page.get("content").isEmpty()).isTrue();
        assertThat(page.get("size").asInt()).isEqualTo(10);
        assertThat(page.get("hasNext").asBoolean()).isFalse();
    }

    @Test
    void pagesOfTen() throws Exception {
        Session a = register();
        for (int i = 0; i < 12; i++) analysis(a, TODAY_TH, 50, 1, "[]", "DONE", i);
        JsonNode p0 = call(get("/api/users/me/history/analyses").param("range", "all"), a.access(), null, 200);
        assertThat(p0.get("content")).hasSize(10);
        assertThat(p0.get("totalPages").asInt()).isEqualTo(2);
        JsonNode p1 = call(get("/api/users/me/history/analyses").param("range", "all").param("page", "1"), a.access(), null, 200);
        assertThat(p1.get("content")).hasSize(2);
    }

    @Test
    void invalidRangeIs400() throws Exception {
        Session a = register();
        JsonNode err = call(get("/api/users/me/history/summary").param("range", "1y"), a.access(), null, 400);
        assertThat(err.toString()).contains("range");
        call(get("/api/users/me/history/analyses").param("range", "x"), a.access(), null, 400);
    }

    @Test
    void likedRecipesAddsDisplayNameAndCaloriesWithoutBreakingShape() throws Exception {
        Session a = register();
        Session b = register();
        UUID recipe = jdbc.queryForObject("SELECT menu_id FROM recipe ORDER BY menu_name LIMIT 1", UUID.class);
        call(post("/api/recipes/" + recipe + "/like"), a.access(), null, 204);

        JsonNode page = call(get("/api/users/me/liked-recipes"), a.access(), null, 200);
        JsonNode item = page.get("content").get(0);
        assertThat(item.get("recipe").get("id").asText()).isEqualTo(recipe.toString());
        assertThat(item.has("likedAt")).isTrue();
        assertThat(item.get("displayName").asText()).isNotBlank();
        assertThat(item.has("calories")).isTrue();
        assertThat(item.get("calories").isNull()).isTrue();
        assertThat(call(get("/api/users/me/liked-recipes"), b.access(), null, 200).get("content").isEmpty()).isTrue();
    }

    /** ปุ่มถูกใจในหน้ารายละเอียดเมนู: สถานะต่อผู้ใช้, ถูกใจ (source DETAIL) / ยกเลิก สลับได้, guest 401, เมนูไม่มี 404 */
    @Test
    void likeStatusTogglesFromDetailPage() throws Exception {
        Session a = register();
        Session b = register();
        UUID recipe = jdbc.queryForObject("SELECT menu_id FROM recipe ORDER BY menu_name LIMIT 1", UUID.class);
        String status = "/api/users/me/liked-recipes/" + recipe;
        assertThat(call(get(status), a.access(), null, 200).get("liked").asBoolean()).isFalse();

        call(post("/api/recipes/" + recipe + "/like"), a.access(), Map.of("source", "DETAIL"), 204);
        assertThat(call(get(status), a.access(), null, 200).get("liked").asBoolean()).isTrue();
        assertThat(call(get(status), b.access(), null, 200).get("liked").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT source FROM user_recipe_likes WHERE user_id = ? AND recipe_id = ?",
                String.class, a.userId(), recipe)).isEqualTo("DETAIL");

        call(delete("/api/recipes/" + recipe + "/like"), a.access(), null, 204);
        assertThat(call(get(status), a.access(), null, 200).get("liked").asBoolean()).isFalse();

        call(get(status), null, null, 401);
        call(get("/api/users/me/liked-recipes/" + UUID.randomUUID()), a.access(), null, 404);
        call(post("/api/recipes/" + recipe + "/like"), a.access(), Map.of("source", "OTHER"), 400);
    }
}
