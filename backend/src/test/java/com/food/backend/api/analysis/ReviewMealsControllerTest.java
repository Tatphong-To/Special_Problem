package com.food.backend.api.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.service.recipe.RecipePresentation;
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
 * แก้รายการมื้อในหน้าตรวจสอบเมนู (/api/analyses/review/meals) + ค้นหาเมนู (/api/recipes/search) — DB จริง, LLM mock.
 * ผู้ใช้ทดสอบขึ้นต้นด้วย "Rvml" ลบหลังแต่ละเทสต์ (likes / user_meal_log / analysis ลบตาม CASCADE)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class ReviewMealsControllerTest {

    private static final String PW = "Ab1234!56";
    private static final ZoneId TH = ZoneId.of("Asia/Bangkok");
    private static final String ADVICE = "{\"advice\":\"วันนี้ควรเพิ่มผักและผลไม้ในมื้อถัดไป และลดเครื่องดื่มหวานลงเพื่อสุขภาพที่ดีขึ้นในระยะยาว\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired SuspectRecipes suspects;
    @Autowired AllergyService allergies;
    @Autowired RecipePresentation presentation;

    @MockitoBean LlmClient llm;

    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void llmAnswers() {
        when(llm.model()).thenReturn("test-model");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn(ADVICE);
    }

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, "Rvml");
    }

    // ---------------- helpers ----------------

    record Session(String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Rvml" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        return new Session(res.get("accessToken").asText(),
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

    /** เมนูที่มีหมู่อาหาร ไม่อยู่ในรายการซ่อน (ลำดับคงที่) */
    private List<UUID> recipes(int n) {
        return jdbc.queryForList("""
                SELECT r.menu_id FROM recipe r
                WHERE EXISTS (SELECT 1 FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                              WHERE ri.menu_id = r.menu_id)
                ORDER BY r.menu_name LIMIT ?""", UUID.class, n + suspects.ids().size())
                .stream().filter(id -> !suspects.isExcluded(id)).limit(n).toList();
    }

    private void like(Session s, UUID recipe, LocalDate day, int hour) throws Exception {
        call(post("/api/recipes/" + recipe + "/like"), s.access(), null, 204);
        OffsetDateTime at = day.atTime(hour, 0).atZone(TH).toOffsetDateTime();
        jdbc.update("UPDATE user_recipe_likes SET created_at = ? WHERE user_id = ? AND recipe_id = ?", at, s.userId(), recipe);
    }

    private JsonNode review(Session s) throws Exception {
        return call(get("/api/analyses/review?date=" + today()), s.access(), null, 200);
    }

    private JsonNode add(Session s, UUID recipe, String slot, int status) throws Exception {
        return call(post("/api/analyses/review/meals"), s.access(),
                Map.of("date", today().toString(), "recipeId", recipe.toString(), "mealSlot", slot), status);
    }

    private static JsonNode item(JsonNode review, UUID recipe, String source) {
        for (JsonNode i : review.get("items")) {
            if (i.get("recipeId").asText().equals(recipe.toString()) && i.get("source").asText().equals(source)) return i;
        }
        return null;
    }

    private static List<String> recipeIds(JsonNode review) {
        List<String> out = new ArrayList<>();
        review.get("items").forEach(i -> out.add(i.get("recipeId").asText()));
        return out;
    }

    // ---------------- tests ----------------

    @Test
    void requiresLogin() throws Exception {
        String id = UUID.randomUUID().toString();
        call(post("/api/analyses/review/meals"), null,
                Map.of("date", today().toString(), "recipeId", id, "mealSlot", "lunch"), 401);
        call(patch("/api/analyses/review/meals/" + id), null, Map.of("mealSlot", "lunch"), 401);
        call(delete("/api/analyses/review/meals/" + id), null, null, 401);
    }

    @Test
    void removeUndoChangeSlotAndAdd_areSaved_andLikeStays() throws Exception {
        Session s = register();
        List<UUID> m = recipes(3);
        like(s, m.get(0), today(), 8);
        like(s, m.get(1), today(), 12);

        JsonNode r = review(s);
        assertThat(r.get("count").asInt()).isEqualTo(2);
        JsonNode first = item(r, m.get(0), "LIKE");
        assertThat(first.get("mealSlot").asText()).isEqualTo("breakfast");
        String firstId = first.get("id").asText();

        // ลบ ("ไม่ได้กิน") → หายจากรายการ แต่ยังถูกใจอยู่
        r = call(delete("/api/analyses/review/meals/" + firstId), s.access(), null, 200);
        assertThat(recipeIds(r)).containsExactly(m.get(1).toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_recipe_likes WHERE user_id = ? AND recipe_id = ?",
                Integer.class, s.userId(), m.get(0))).isEqualTo(1);
        assertThat(review(s).get("count").asInt()).isEqualTo(1);

        // เลิกทำ
        r = call(patch("/api/analyses/review/meals/" + firstId), s.access(), Map.of("excluded", false), 200);
        assertThat(r.get("count").asInt()).isEqualTo(2);

        // เปลี่ยนมื้อ → อ่านใหม่ยังอยู่ และเรียงตามมื้อ
        call(patch("/api/analyses/review/meals/" + firstId), s.access(), Map.of("mealSlot", "dinner"), 200);
        r = review(s);
        assertThat(item(r, m.get(0), "LIKE").get("mealSlot").asText()).isEqualTo("dinner");
        assertThat(item(r, m.get(0), "LIKE").get("mealLabel").asText()).isEqualTo("มื้อเย็น");
        assertThat(recipeIds(r)).containsExactly(m.get(1).toString(), m.get(0).toString());

        // เพิ่มเอง → source MANUAL + มื้อที่เลือก; ภาพรวมหมู่อาหารรวมเมนูที่เพิ่ม
        r = add(s, m.get(2), "late", 201);
        JsonNode manual = item(r, m.get(2), "MANUAL");
        assertThat(manual).isNotNull();
        assertThat(manual.get("mealLabel").asText()).isEqualTo("มื้อดึก");
        assertThat(r.get("count").asInt()).isEqualTo(3);
        assertThat(r.get("manualCount").asInt()).isEqualTo(1);
        JsonNode groups = r.get("overview").get("groups");
        manual.get("foodGroups").forEach(g -> groups.forEach(x -> {
            if (x.get("key").asText().equals(g.asText())) assertThat(x.get("present").asBoolean()).isTrue();
        }));

        // ซ้ำมื้อเดิม → 400; ต่างมื้อ → ได้
        JsonNode dup = add(s, m.get(2), "late", 400);
        assertThat(dup.get("fieldErrors").get("mealSlot").asText()).isEqualTo("มีเมนูนี้ในมื้อดึกแล้ว");
        add(s, m.get(2), "lunch", 201);
        // เปลี่ยนมื้อของเมนูที่ถูกใจให้ชนกับเมนูเดียวกันที่เพิ่มเอง → 400
        add(s, m.get(1), "breakfast", 201);
        call(patch("/api/analyses/review/meals/" + item(r, m.get(1), "LIKE").get("id").asText()), s.access(),
                Map.of("mealSlot", "breakfast"), 400);

        // ลบเมนูที่เพิ่มเอง
        call(delete("/api/analyses/review/meals/" + manual.get("id").asText()), s.access(), null, 200);
        assertThat(item(review(s), m.get(2), "MANUAL").get("mealSlot").asText()).isEqualTo("lunch");

        // ค่าที่ไม่ถูกต้อง
        add(s, m.get(2), "brunch", 400);
        call(post("/api/analyses/review/meals"), s.access(),
                Map.of("date", today().minusDays(7).toString(), "recipeId", m.get(2).toString(), "mealSlot", "lunch"), 400);
        call(post("/api/analyses/review/meals"), s.access(),
                Map.of("date", today().toString(), "recipeId", UUID.randomUUID().toString(), "mealSlot", "lunch"), 400);
        call(patch("/api/analyses/review/meals/" + firstId), s.access(), Map.of(), 400);
    }

    @Test
    void userCannotEditAnotherUsersMeals() throws Exception {
        Session a = register();
        Session b = register();
        List<UUID> m = recipes(2);
        like(b, m.get(0), today(), 9);
        JsonNode rb = add(b, m.get(1), "lunch", 201);
        for (JsonNode i : rb.get("items")) {
            String id = i.get("id").asText();
            call(patch("/api/analyses/review/meals/" + id), a.access(), Map.of("mealSlot", "late"), 404);
            call(delete("/api/analyses/review/meals/" + id), a.access(), null, 404);
        }
        call(delete("/api/analyses/review/meals/" + UUID.randomUUID()), a.access(), null, 404);
        JsonNode after = review(b);
        assertThat(after.get("count").asInt()).isEqualTo(2);
        after.get("items").forEach(i -> assertThat(i.get("mealSlot").asText()).isNotEqualTo("late"));
        assertThat(review(a).get("count").asInt()).isZero();
    }

    @Test
    void moreThanTenManualMealsPerDay_is400() throws Exception {
        Session s = register();
        List<UUID> m = recipes(11);
        for (int i = 0; i < 10; i++) add(s, m.get(i), "lunch", 201);
        JsonNode over = add(s, m.get(10), "lunch", 400);
        assertThat(over.get("fieldErrors").get("recipeId").asText()).isEqualTo("เพิ่มเมนูเองได้ไม่เกิน 10 รายการต่อวัน");

        // ลบแล้วเพิ่มได้อีก; คืนรายการที่ลบตอนเต็ม → 400
        JsonNode r = review(s);
        String removed = item(r, m.get(0), "MANUAL").get("id").asText();
        call(delete("/api/analyses/review/meals/" + removed), s.access(), null, 200);
        add(s, m.get(10), "lunch", 201);
        call(patch("/api/analyses/review/meals/" + removed), s.access(), Map.of("excluded", false), 400);
        assertThat(review(s).get("manualCount").asInt()).isEqualTo(10);
    }

    @Test
    void searchHidesSuspectAndAllergenMenus() throws Exception {
        assertThat(call(get("/api/recipes/search?q=ก"), null, null, 200)).isEmpty();      // สั้นกว่า 2 ตัวอักษร

        JsonNode guest = call(get("/api/recipes/search?q=กุ้ง"), null, null, 200);
        assertThat(guest).isNotEmpty();
        assertThat(guest.size()).isLessThanOrEqualTo(20);
        JsonNode first = guest.get(0);
        assertThat(first.get("name").asText()).contains("กุ้ง");
        assertThat(first.has("foodGroups")).isTrue();
        guest.forEach(r -> assertThat(suspects.isExcluded(UUID.fromString(r.get("id").asText()))).isFalse());

        // ค้นชื่อของเมนูในรายการซ่อนตรง ๆ → ไม่มีเมนูนั้น
        UUID hidden = suspects.ids().iterator().next();
        String hiddenName = presentation.shortName(
                jdbc.queryForObject("SELECT menu_name FROM recipe WHERE menu_id = ?", String.class, hidden));
        JsonNode byHiddenName = call(get("/api/recipes/search").param("q", hiddenName), null, null, 200);
        byHiddenName.forEach(r -> assertThat(r.get("id").asText()).isNotEqualTo(hidden.toString()));

        // แพ้กุ้ง → ไม่มีเมนูที่มีกุ้ง/กะปิ
        Session s = register();
        jdbc.update("UPDATE users SET allergies = '{\"keys\":[\"shrimp\"],\"custom\":[]}'::jsonb WHERE id = ?", s.userId());
        Set<UUID> blocked = allergies.blockedMenus(s.userId());
        JsonNode mine = call(get("/api/recipes/search?q=กุ้ง"), s.access(), null, 200);
        mine.forEach(r -> assertThat(blocked).doesNotContain(UUID.fromString(r.get("id").asText())));
        assertThat(mine.size()).isLessThan(guest.size());
    }

    @Test
    void analysisUsesEditedList() throws Exception {
        Session s = register();
        List<UUID> m = recipes(3);
        like(s, m.get(0), today(), 8);
        like(s, m.get(1), today(), 12);
        JsonNode r = review(s);
        call(delete("/api/analyses/review/meals/" + item(r, m.get(0), "LIKE").get("id").asText()), s.access(), null, 200);
        add(s, m.get(2), "dinner", 201);

        // ลบหมด → วิเคราะห์ไม่ได้ (400)
        Session empty = register();
        like(empty, m.get(0), today(), 9);
        JsonNode er = review(empty);
        call(delete("/api/analyses/review/meals/" + er.get("items").get(0).get("id").asText()), empty.access(), null, 200);
        call(post("/api/analyses"), empty.access(), request(), 400);

        String id = call(post("/api/analyses"), s.access(), request(), 201).get("id").asText();
        for (int i = 0; i < 100; i++) {
            String st = call(get("/api/analyses/" + id + "/status"), s.access(), null, 200).get("status").asText();
            if (st.matches("DONE|FAILED")) break;
            Thread.sleep(100);
        }
        JsonNode res = call(get("/api/analyses/" + id), s.access(), null, 200);
        assertThat(res.get("status").asText()).isEqualTo("DONE");
        List<String> eaten = new ArrayList<>();
        res.get("meals").forEach(x -> eaten.add(x.get("recipeId").asText() + "/" + x.get("mealLabel").asText()));
        assertThat(eaten).containsExactly(m.get(1) + "/มื้อกลางวัน", m.get(2) + "/มื้อเย็น");

        Set<String> expected = new HashSet<>();
        for (UUID id2 : List.of(m.get(1), m.get(2))) {
            expected.addAll(jdbc.queryForList("""
                    SELECT DISTINCT g.food_group FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                    WHERE ri.menu_id = ?""", String.class, id2));
        }
        res.get("foodGroups").forEach(g -> assertThat(g.get("present").asBoolean()).isEqualTo(expected.contains(g.get("key").asText())));
        // การ์ดหน้าแรกนับรายการหลังแก้
        assertThat(call(get("/api/analyses/latest-summary"), s.access(), null, 200).get("todayCount").asInt()).isEqualTo(2);
    }

    private static Map<String, Object> request() {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("date", today().toString());
        b.put("weightKg", 55.0);
        b.put("heightCm", 160.0);
        b.put("age", 25);
        b.put("gender", "female");
        b.put("answers", Map.of("snack", "once", "sweet_drink", "1", "extra_seasoning", "some",
                "breakfast", "yes", "on_time", "yes", "grazing", "some"));
        return b;
    }
}
