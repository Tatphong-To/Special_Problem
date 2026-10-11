package com.food.backend.api.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.recipe.SuspectRecipes;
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
 * GET /api/users/me/dashboard/trends (DB จริง, Clock ตั้งเวลาได้). เวลาทดสอบ = 2026-10-04 00:30 เวลาไทย.
 * ผู้ใช้ทดสอบขึ้นต้นด้วย "Trnd" ลบหลังแต่ละเทสต์ (eating_analysis ลบตาม CASCADE)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(MutableClock.Config.class)
class TrendsControllerTest {

    private static final String PW = "Ab1234!56";
    private static final Instant NOW = Instant.parse("2026-10-03T17:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 4);
    private static final List<String> ALL = List.of("protein", "carb", "mineral", "vitamin", "fat");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired AllergyService allergies;
    @Autowired SuspectRecipes suspects;

    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void fixClock() {
        clock.set(NOW);
    }

    @AfterEach
    void cleanup() {
        clock.reset();
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, "Trnd");
    }

    record Session(String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Trnd" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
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

    private JsonNode trends(Session s, Integer days) throws Exception {
        var req = get("/api/users/me/dashboard/trends");
        if (days != null) req.param("days", days.toString());
        return call(req, s.access(), null, 200);
    }

    /** ผลวิเคราะห์ (present → missing = ที่เหลือ) */
    private UUID analysis(Session s, LocalDate day, int minute, int total, String status, List<String> present) throws Exception {
        UUID id = UUID.randomUUID();
        OffsetDateTime at = day.atTime(12, 0).atOffset(ZoneOffset.ofHours(7)).plusMinutes(minute);
        List<String> missing = ALL.stream().filter(g -> !present.contains(g)).toList();
        jdbc.update("""
                INSERT INTO eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
                  bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score,
                  level, advice, advice_source, answers, created_at, finished_at)
                VALUES (?, ?, ?, ?, 3, 55, 160, 25, 'female', 21.5, 'ปกติ', ?::jsonb, 0, 0, 0, 0, ?, 'GOOD', 'x', 'llm', '{}'::jsonb, ?, ?)""",
                id, s.userId(), day, status, json.writeValueAsString(Map.of("present", present, "missing", missing)), total, at, at);
        return id;
    }

    private static Map<LocalDate, JsonNode> points(JsonNode t) {
        Map<LocalDate, JsonNode> m = new LinkedHashMap<>();
        t.get("points").forEach(p -> m.put(LocalDate.parse(p.get("date").asText()), p));
        return m;
    }

    @Test
    void requiresLoginAndValidDays() throws Exception {
        call(get("/api/users/me/dashboard/trends"), null, null, 401);
        Session s = register();
        assertThat(call(get("/api/users/me/dashboard/trends").param("days", "14"), s.access(), null, 400).toString()).contains("days");
        assertThat(trends(s, null).get("days").asInt()).isEqualTo(7);
    }

    @Test
    void pointsAverageAndChange_useLatestAnalysisPerDay() throws Exception {
        Session s = register();
        analysis(s, TODAY, 0, 50, "DONE", List.of("protein", "carb"));
        UUID latest = analysis(s, TODAY, 30, 72, "DONE", List.of("protein", "carb", "mineral"));
        analysis(s, TODAY, 45, 99, "FAILED", List.of("protein"));                 // ไม่นับ
        analysis(s, TODAY.minusDays(3), 0, 61, "DONE", List.of("protein", "carb"));
        analysis(s, TODAY.minusDays(7), 0, 90, "DONE", List.of("protein"));        // ช่วงก่อนหน้าของ 7 วัน
        analysis(s, TODAY.minusDays(10), 0, 70, "DONE", ALL);

        // ผู้ใช้อื่นไม่เห็นข้อมูลนี้
        Session other = register();
        assertThat(trends(other, 7).get("recordedDays").asInt()).isZero();

        JsonNode w = trends(s, 7);
        Map<LocalDate, JsonNode> p = points(w);
        assertThat(p).hasSize(7);
        assertThat(p.keySet()).first().isEqualTo(TODAY.minusDays(6));
        assertThat(p.get(TODAY).get("score").asInt()).isEqualTo(72);
        assertThat(p.get(TODAY).get("analysisId").asText()).isEqualTo(latest.toString());
        assertThat(p.get(TODAY).get("level").get("label").asText()).isEqualTo("ดี");
        assertThat(p.get(TODAY.minusDays(3)).get("score").asInt()).isEqualTo(61);
        assertThat(p.get(TODAY.minusDays(1)).get("score").isNull()).isTrue();      // ไม่มีข้อมูล → null ไม่ใช่ 0
        assertThat(p.values().stream().filter(x -> !x.get("score").isNull()).count()).isEqualTo(2);
        assertThat(w.get("recordedDays").asInt()).isEqualTo(2);
        assertThat(w.get("enough").asBoolean()).isTrue();
        assertThat(w.get("average").asInt()).isEqualTo(67);                          // (72 + 61) / 2 = 66.5 → 67
        assertThat(w.get("changeFromPrevious").asInt()).isEqualTo(-13);              // 67 − round((90 + 70) / 2 = 80)

        JsonNode m = trends(s, 30);
        assertThat(m.get("points")).hasSize(30);
        assertThat(m.get("recordedDays").asInt()).isEqualTo(4);
        assertThat(m.get("average").asInt()).isEqualTo(73);                          // (72 + 61 + 90 + 70) / 4 = 73.25
        assertThat(m.get("changeFromPrevious").isNull()).isTrue();                   // 30 วันก่อนหน้าไม่มีข้อมูล

        JsonNode bands = w.get("bands");
        assertThat(bands).hasSize(3);
        assertThat(bands.get(0).get("from").asInt()).isEqualTo(80);
        assertThat(bands.get(0).get("tone").asText()).isEqualTo("good");
        assertThat(bands.get(1).get("from").asInt()).isEqualTo(60);
        assertThat(bands.get(1).get("to").asInt()).isEqualTo(79);
        assertThat(bands.get(2).get("to").asInt()).isEqualTo(59);
    }

    @Test
    void mostMissedGroupAndSafeRecommendations() throws Exception {
        Session s = register();
        jdbc.update("UPDATE users SET allergies = '{\"keys\":[\"shrimp\"],\"custom\":[]}'::jsonb WHERE id = ?", s.userId());
        analysis(s, TODAY, 0, 60, "DONE", List.of("protein", "carb"));                       // ขาด mineral vitamin fat
        analysis(s, TODAY.minusDays(1), 0, 65, "DONE", List.of("protein", "carb", "vitamin")); // ขาด mineral fat
        analysis(s, TODAY.minusDays(2), 0, 70, "DONE", List.of("protein", "carb", "fat"));     // ขาด mineral vitamin

        JsonNode t = trends(s, 7);
        Map<String, Integer> missed = new LinkedHashMap<>();
        t.get("missingGroups").forEach(g -> {
            missed.put(g.get("key").asText(), g.get("missedDays").asInt());
            assertThat(g.get("recordedDays").asInt()).isEqualTo(3);
        });
        assertThat(missed).containsExactly(Map.entry("protein", 0), Map.entry("carb", 0), Map.entry("mineral", 3),
                Map.entry("vitamin", 2), Map.entry("fat", 2));
        JsonNode most = t.get("mostMissedGroup");
        assertThat(most.get("key").asText()).isEqualTo("mineral");
        assertThat(most.get("labelWithExample").asText()).isEqualTo("เกลือแร่ (ผัก)");

        Set<UUID> blocked = allergies.blockedMenus(s.userId());
        JsonNode recs = t.get("recommendations");
        assertThat(recs).hasSize(4);
        Set<String> names = new HashSet<>();
        for (JsonNode r : recs) {
            UUID id = UUID.fromString(r.get("id").asText());
            assertThat(r.get("foodGroups").toString()).contains("mineral");
            assertThat(blocked).doesNotContain(id);
            assertThat(suspects.isExcluded(id)).isFalse();
            // รูปของเราเท่านั้น (V18): ยังไม่มี → null, มี → Cloudinary — ไม่ส่งรูป aroifin แล้ว
            assertThat(r.get("imageUrl").isNull() || r.get("imageUrl").asText().startsWith("https://res.cloudinary.com/")).isTrue();
            assertThat(names.add(r.get("name").asText())).isTrue();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                    WHERE ri.menu_id = ? AND g.food_group = 'mineral'""", Integer.class, id)).isPositive();
        }
        // คงที่ภายในวันเดียวกัน
        assertThat(trends(s, 7).get("recommendations")).isEqualTo(recs);
    }

    @Test
    void fewerThanTwoDays_notEnough_andNothingMissing_hasNoRecommendations() throws Exception {
        Session s = register();
        analysis(s, TODAY, 0, 88, "DONE", ALL);
        JsonNode t = trends(s, 7);
        assertThat(t.get("enough").asBoolean()).isFalse();
        assertThat(t.get("recordedDays").asInt()).isEqualTo(1);
        assertThat(t.get("mostMissedGroup").isNull()).isTrue();
        assertThat(t.get("recommendations")).isEmpty();

        analysis(s, TODAY.minusDays(20), 0, 40, "DONE", ALL);
        assertThat(trends(s, 7).get("enough").asBoolean()).isFalse();               // นอกช่วง 7 วัน
        assertThat(trends(s, 30).get("enough").asBoolean()).isTrue();
        assertThat(trends(s, 30).get("average").asInt()).isEqualTo(64);
    }
}
