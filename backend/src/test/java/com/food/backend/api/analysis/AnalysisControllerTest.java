package com.food.backend.api.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.service.recipe.SuspectRecipes;
import com.food.backend.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * /api/analyses/* (DB จริง, LLM เป็น mock). ผู้ใช้ทดสอบขึ้นต้นด้วย "Anly" ลบหลังแต่ละเทสต์ (analysis/likes CASCADE)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AnalysisControllerTest {

    private static final String PW = "Ab1234!56";
    private static final ZoneId TH = ZoneId.of("Asia/Bangkok");
    private static final String ADVICE = "{\"advice\":\"วันนี้ควรเพิ่มผักและผลไม้ในมื้อถัดไป และลดเครื่องดื่มหวานลงเพื่อสุขภาพที่ดีขึ้นในระยะยาว\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired SuspectRecipes suspects;

    @MockitoBean LlmClient llm;

    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void llmAnswers() {
        when(llm.model()).thenReturn("test-model");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn(ADVICE);
    }

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);          // + ตัวนับโควตา/OTP ที่ไม่มี FK
        TestUsers.sweep(jdbc, "Anly");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    // ---------------- helpers ----------------

    record Session(String username, String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Anly" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        return new Session(u, res.get("accessToken").asText(),
                jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u));
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private static LocalDate today() {
        return LocalDate.now(TH);
    }

    /** เมนูที่มีรูปและมีหมู่อาหาร ไม่ใช่เมนูทอด (ลำดับคงที่) */
    private List<UUID> recipesWithGroups(int n) {
        return jdbc.queryForList("""
                SELECT r.menu_id FROM recipe r
                WHERE r.image_url IS NOT NULL AND r.image_url <> ''
                  AND EXISTS (SELECT 1 FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                              WHERE ri.menu_id = r.menu_id)
                ORDER BY r.menu_name LIMIT ?""", UUID.class, n);
    }

    /** ถูกใจเมนูแล้วตั้งเวลาที่กดเป็นเวลาไทยของวันนั้น */
    private void like(Session s, UUID recipe, LocalDate day, int hour, int minute) throws Exception {
        call(post("/api/recipes/" + recipe + "/like"), s.access(), null, 204);
        OffsetDateTime at = day.atTime(hour, minute).atZone(TH).toOffsetDateTime();
        jdbc.update("UPDATE user_recipe_likes SET created_at = ? WHERE user_id = ? AND recipe_id = ?", at, s.userId(), recipe);
    }

    private Set<String> groupsOf(UUID recipe) {
        return new HashSet<>(jdbc.queryForList("""
                SELECT DISTINCT g.food_group FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                WHERE ri.menu_id = ?""", String.class, recipe));
    }

    private static Map<String, Object> request(LocalDate date, String gender) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", date.toString());
        m.put("weightKg", 55.0);
        m.put("heightCm", 160.0);
        m.put("age", 25);
        m.put("gender", gender);
        m.put("answers", Map.of("snack", "once", "sweet_drink", "1", "extra_seasoning", "some",
                "breakfast", "yes", "on_time", "yes", "grazing", "some"));
        return m;
    }

    private JsonNode awaitFinished(Session s, String id) throws Exception {
        for (int i = 0; i < 100; i++) {
            JsonNode st = call(get("/api/analyses/" + id + "/status"), s.access(), null, 200);
            if (st.get("status").asText().matches("DONE|FAILED")) return st;
            Thread.sleep(100);
        }
        throw new AssertionError("analysis did not finish");
    }

    private void insertDone(Session s, LocalDate day, int total, String level, OffsetDateTime createdAt) {
        jdbc.update("""
                INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
                  bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score,
                  level, advice, advice_source, answers, created_at, finished_at)
                VALUES (?, ?, 'DONE', 3, 55, 160, 25, 'female', 21.5, 'ปกติ', '{"present":["protein"],"missing":[]}'::jsonb,
                        0, 0, 0, 0, ?, ?, 'x', 'template', '{}'::jsonb, ?, ?)""",
                s.userId(), day, total, level, createdAt, createdAt);
    }

    // ---------------- tests ----------------

    @Test
    void requiresLogin() throws Exception {
        String id = UUID.randomUUID().toString();
        call(get("/api/analyses/config"), null, null, 401);
        call(get("/api/analyses/review"), null, null, 401);
        call(get("/api/analyses/latest-summary"), null, null, 401);
        call(post("/api/analyses"), null, request(today(), "female"), 401);
        call(get("/api/analyses/" + id + "/status"), null, null, 401);
        call(get("/api/analyses/" + id), null, null, 401);
        call(post("/api/analyses/" + id + "/retry"), null, null, 401);
    }

    @Test
    void fullFlowReviewAnalyseResultHistoryAndProfile() throws Exception {
        Session s = register();
        List<UUID> menus = recipesWithGroups(3);
        like(s, menus.get(0), today(), 8, 0);
        like(s, menus.get(1), today(), 12, 30);
        like(s, menus.get(2), today(), 21, 15);

        // review: ตามเวลาที่กด + มื้อ + หมู่อาหารจาก ingredient_food_group
        JsonNode review = call(get("/api/analyses/review"), s.access(), null, 200);
        assertThat(review.get("count").asInt()).isEqualTo(3);
        assertThat(review.get("today").asBoolean()).isTrue();
        List<String> slots = new ArrayList<>();
        Set<String> union = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            JsonNode item = review.get("items").get(i);
            assertThat(item.get("recipeId").asText()).isEqualTo(menus.get(i).toString());
            slots.add(item.get("mealLabel").asText());
            Set<String> got = new HashSet<>();
            item.get("foodGroups").forEach(g -> got.add(g.asText()));
            assertThat(got).isEqualTo(groupsOf(menus.get(i)));
            union.addAll(got);
        }
        assertThat(slots).containsExactly("มื้อเช้า", "มื้อกลางวัน", "มื้อดึก");
        JsonNode overview = review.get("overview");
        assertThat(overview.get("groups")).hasSize(5);
        overview.get("groups").forEach(g -> assertThat(g.get("present").asBoolean()).isEqualTo(union.contains(g.get("key").asText())));
        if (union.size() < 5) assertThat(overview.get("message").asText()).startsWith("ระบบตรวจพบว่าคุณยังขาดสารอาหารในหมวด").endsWith("สำหรับวันนี้");

        // วิเคราะห์ (async) → DONE
        String id = call(post("/api/analyses"), s.access(), request(today(), "other"), 201).get("id").asText();
        assertThat(awaitFinished(s, id).get("status").asText()).isEqualTo("DONE");

        JsonNode r = call(get("/api/analyses/" + id), s.access(), null, 200);
        assertThat(r.get("person").get("bmi").decimalValue()).isEqualByComparingTo("21.5");
        assertThat(r.get("person").get("bmiCategory").asText()).isEqualTo("ปกติ");
        assertThat(r.get("person").get("genderLabel").asText()).isEqualTo("อื่นๆ");
        int sum = 0;
        for (JsonNode c : r.get("scores").get("categories")) {
            assertThat(c.get("score").asInt()).isBetween(0, 25);
            sum += c.get("score").asInt();
        }
        assertThat(r.get("scores").get("total").asInt()).isEqualTo(sum);
        int beneficial = r.get("scores").get("categories").get(0).get("score").asInt();
        int expected = Math.min(25, union.size() * 4 + (union.contains("mineral") && union.contains("vitamin") ? 5 : 0));
        assertThat(beneficial).isEqualTo(expected);
        assertThat(r.get("adviceSource").asText()).isEqualTo("llm");
        assertThat(r.get("meals")).hasSize(3);

        // เมนูแนะนำ: ไม่ซ้ำที่กิน, มีรูป, ไม่อยู่ในรายการซ่อน, มีหมู่ที่ขาด
        List<String> missing = new ArrayList<>();
        r.get("missing").forEach(m -> missing.add(m.asText()));
        JsonNode recs = r.get("recommendations");
        assertThat(recs).hasSize(8);
        for (JsonNode rec : recs) {
            UUID rid = UUID.fromString(rec.get("id").asText());
            assertThat(menus).doesNotContain(rid);
            // รูปของเราเท่านั้น (V18): ยังไม่มี → null, มี → Cloudinary — ไม่ส่งรูป aroifin แล้ว
            assertThat(rec.get("imageUrl").isNull() || rec.get("imageUrl").asText().startsWith("https://res.cloudinary.com/")).isTrue();
            assertThat(suspects.isExcluded(rid)).isFalse();
            if (!missing.isEmpty()) assertThat(groupsOf(rid)).containsAnyElementsOf(missing);
        }

        // บันทึกข้อมูลพื้นฐานกลับโปรไฟล์ (รวมเพศ "อื่นๆ")
        Map<String, Object> user = jdbc.queryForMap("SELECT age, gender, weight_kg, height_cm FROM users WHERE id = ?", s.userId());
        assertThat(user.get("gender")).isEqualTo("other");
        assertThat(((Number) user.get("age")).intValue()).isEqualTo(25);
        JsonNode me = call(get("/api/users/me"), s.access(), null, 200);
        assertThat(me.get("gender").asText()).isEqualTo("other");

        // หน้าประวัติเห็นผล
        JsonNode summary = call(get("/api/users/me/history/summary").param("range", "today"), s.access(), null, 200);
        assertThat(summary.get("avgScore").asDouble()).isEqualTo(r.get("scores").get("total").asDouble());
        assertThat(summary.get("avgMealsPerDay").asDouble()).isEqualTo(3.0);
        JsonNode rows = call(get("/api/users/me/history/analyses").param("range", "7d"), s.access(), null, 200);
        assertThat(rows.get("content")).hasSize(1);
        JsonNode row = rows.get("content").get(0);
        assertThat(row.get("id").asText()).isEqualTo(id);
        assertThat(row.get("itemCount").asInt()).isEqualTo(3);
        assertThat(row.get("foodGroups")).hasSize(5);
        assertThat(row.get("status").get("label").asText()).isNotBlank();

        // การ์ดสรุป: ครั้งแรกไม่มีผลต่าง
        JsonNode latest = call(get("/api/analyses/latest-summary"), s.access(), null, 200);
        assertThat(latest.get("latest").get("id").asText()).isEqualTo(id);
        assertThat(latest.get("delta").isNull()).isTrue();
        assertThat(latest.get("todayCount").asInt()).isEqualTo(3);
    }

    @Test
    void otherUsersResultIsNotFound() throws Exception {
        Session a = register();
        Session b = register();
        like(a, recipesWithGroups(1).get(0), today(), 9, 0);
        String id = call(post("/api/analyses"), a.access(), request(today(), "female"), 201).get("id").asText();
        awaitFinished(a, id);
        call(get("/api/analyses/" + id), b.access(), null, 404);
        call(get("/api/analyses/" + id + "/status"), b.access(), null, 404);
        call(post("/api/analyses/" + id + "/retry"), b.access(), null, 404);
        assertThat(call(get("/api/users/me/history/analyses"), b.access(), null, 200).get("content")).isEmpty();
    }

    @Test
    void dailyLimitGives429() throws Exception {
        Session s = register();
        like(s, recipesWithGroups(1).get(0), today(), 9, 0);
        for (int i = 0; i < 10; i++) insertDone(s, today(), 50, "FAIR", OffsetDateTime.now());
        JsonNode err = call(post("/api/analyses"), s.access(), request(today(), "female"), 429);
        assertThat(err.get("error").asText()).isEqualTo("ANALYSIS_DAILY_LIMIT");
    }

    @Test
    void invalidRequestsAre400() throws Exception {
        Session s = register();
        call(post("/api/analyses"), s.access(), request(today(), "female"), 400);                 // ไม่มีเมนูวันนี้
        like(s, recipesWithGroups(1).get(0), today(), 9, 0);
        call(post("/api/analyses"), s.access(), request(today().minusDays(7), "female"), 400);    // เกิน 7 วัน
        call(post("/api/analyses"), s.access(), request(today().plusDays(1), "female"), 400);     // อนาคต
        call(get("/api/analyses/review").param("date", today().minusDays(7).toString()), s.access(), null, 400);
        Map<String, Object> bad = request(today(), "female");
        bad.put("answers", Map.of("snack", "once"));
        call(post("/api/analyses"), s.access(), bad, 400);                                         // ตอบไม่ครบ
        Map<String, Object> weight = request(today(), "female");
        weight.put("weightKg", 10);
        call(post("/api/analyses"), s.access(), weight, 400);                                      // ช่วงเดียวกับโปรไฟล์
        call(post("/api/analyses"), s.access(), request(today(), "x"), 400);
    }

    @Test
    void llmDownStillFinishesWithTemplate() throws Exception {
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenThrow(new LlmClient.LlmException("down"));
        Session s = register();
        like(s, recipesWithGroups(1).get(0), today(), 9, 0);
        String id = call(post("/api/analyses"), s.access(), request(today(), "male"), 201).get("id").asText();
        assertThat(awaitFinished(s, id).get("status").asText()).isEqualTo("DONE");
        JsonNode r = call(get("/api/analyses/" + id), s.access(), null, 200);
        assertThat(r.get("adviceSource").asText()).isEqualTo("template");
        assertThat(r.get("advice").asText()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT llm_model FROM eating_analysis WHERE id = ?::uuid", String.class, id)).isNull();
    }

    @Test
    void latestSummaryShowsDeltaFromPreviousAnalysis() throws Exception {
        Session s = register();
        JsonNode none = call(get("/api/analyses/latest-summary"), s.access(), null, 200);
        assertThat(none.get("latest").isNull()).isTrue();
        assertThat(none.get("todayCount").asInt()).isZero();
        OffsetDateTime now = OffsetDateTime.now();
        insertDone(s, today().minusDays(1), 60, "GOOD", now.minusDays(1));
        insertDone(s, today(), 72, "GOOD", now.minusMinutes(1));
        JsonNode latest = call(get("/api/analyses/latest-summary"), s.access(), null, 200);
        assertThat(latest.get("latest").get("totalScore").asInt()).isEqualTo(72);
        assertThat(latest.get("latest").get("level").get("label").asText()).isEqualTo("ดี");
        assertThat(latest.get("delta").asInt()).isEqualTo(12);
        insertDone(s, today(), 55, "FAIR", now);
        assertThat(call(get("/api/analyses/latest-summary"), s.access(), null, 200).get("delta").asInt()).isEqualTo(-17);
    }

    @Test
    void failedAnalysisCanBeRetried() throws Exception {
        Session s = register();
        like(s, recipesWithGroups(1).get(0), today(), 9, 0);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender,
                  answers, failure_reason, created_at, finished_at)
                VALUES (?, ?, ?, 'FAILED', 0, 55, 160, 25, 'female',
                  '{"snack":"none","sweet_drink":"0","extra_seasoning":"never","breakfast":"yes","on_time":"yes","grazing":"no"}'::jsonb,
                  'x', now(), now())""", id, s.userId(), today());
        call(post("/api/analyses/" + id + "/retry"), s.access(), null, 200);
        assertThat(awaitFinished(s, id.toString()).get("status").asText()).isEqualTo("DONE");
        assertThat(call(get("/api/analyses/" + id), s.access(), null, 200).get("scores").get("total").asInt()).isPositive();
    }

    @Test
    void configListsGroupsAndQuestions() throws Exception {
        Session s = register();
        JsonNode c = call(get("/api/analyses/config"), s.access(), null, 200);
        assertThat(c.get("foodGroups")).hasSize(5);
        assertThat(c.get("foodGroups").get(2).get("label").asText()).isEqualTo("เกลือแร่");
        assertThat(c.get("questions")).hasSize(6);
        assertThat(c.get("reviewDays").asInt()).isEqualTo(7);
    }
}
