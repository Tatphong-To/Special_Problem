package com.food.backend.api.recommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.analysis.RecommendationService;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecommendableRecipes;
import com.food.backend.support.TestSettings;
import com.food.backend.support.TestUsers;
import com.food.backend.service.admin.AppSettings;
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

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * ซ่อนเมนูที่ไม่ใช่มื้ออาหาร (app.non-meal.exclude=true, DB จริง): ไม่มีในการแนะนำทุกจุด แต่ค้นหาเพิ่มมื้อ / หน้ารายละเอียด ยังเห็น;
 * ตัวเลือก "รสหวาน" ซ่อนแต่ค่าที่บันทึกไว้ยังอยู่. ผู้ใช้ "Gnml" ถูกลบหลังแต่ละเทสต์
 */
@SpringBootTest(properties = "app.random.user-daily-limit=100")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class NonMealRecommendationTest {

    private static final String PW = "Ab1234!56";
    private static final String PREFIX = "Gnml";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecommendableRecipes recommendable;
    @Autowired MenuIndex index;
    @Autowired RecommendationService recommendations;
    @Autowired PreferenceProfileService profiles;
    @Autowired AppSettings settings;

    @MockitoBean LlmClient llm;

    private final List<String> created = new ArrayList<>();
    private List<Map<String, Object>> savedSettings;
    private final String ip = "10.92." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(1, 255);

    @BeforeEach
    void llmPicksFirst() {
        savedSettings = TestSettings.useDefaults(jdbc, settings);   // ค่าเริ่มต้นจาก application.yml (DB จริงอาจมีค่าที่แอดมินตั้งไว้)
        when(llm.model()).thenReturn("mock");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenAnswer(inv -> {
            JsonNode p = json.readTree((String) inv.getArgument(1));
            if (p.has("เมนูที่เลือกแล้ว")) return "{\"reply\":\"แนะนำเมนูให้แล้วนะ\"}";
            int count = p.get("จำนวนที่ต้องเลือก").asInt();
            List<Integer> ids = new ArrayList<>();
            for (int i = 1; ids.size() < count && i <= p.get("ตัวเลือก").size(); i++) ids.add(i);
            return json.writeValueAsString(Map.of("offTopic", false, "recipeIds", ids, "reply", "ลองดูนะ น่าจะถูกใจ"));
        });
    }

    @AfterEach
    void cleanup() {
        TestSettings.restore(jdbc, settings, savedSettings);
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, PREFIX);
    }

    // ---------------- เทสต์ ----------------

    @Test
    void switchIsOnWithGeneratedList() {
        assertThat(recommendable.nonMealExcluded()).isTrue();
        assertThat(recommendable.hiddenIds()).hasSizeGreaterThan(150);
        assertThat(index.menus().keySet()).doesNotContainAnyElementsOf(recommendable.hiddenIds());   // แชต AI + แนวโน้ม Dashboard
    }

    @Test
    void fiftySpinsAndBannersNeverShowHiddenMenus() throws Exception {
        Session s = register();
        call(put("/api/users/me/food-preferences"), s.access(), Map.of("preferences", List.of("sweet", "fried")), 200);
        for (int i = 0; i < 50; i++) {
            JsonNode r = call(post("/api/recommend/random/spin"), s.access(), Map.of(), 200);
            assertThat(recommendable.isHidden(id(r.get("recipe")))).as("spin %d %s", i, r.get("recipe").get("menuName")).isFalse();
        }
        for (int i = 0; i < 5; i++) {
            for (JsonNode b : call(post("/api/recommend/random/banner"), s.access(), Map.of(), 200)) {
                assertThat(recommendable.isHidden(id(b))).isFalse();
            }
        }
    }

    @Test
    void homeCardsExcludeHiddenMenus() throws Exception {
        for (String tag : List.of("อาหารตามสั่ง", "เมนูกับข้าว", "เมนูผัด", "เมนูของหวาน", "เมนูเครื่องดื่ม")) {
            JsonNode page = call(get("/api/recipes?size=100&sort=newest&tags=" + tag), null, null, 200);
            page.get("content").forEach(r -> assertThat(recommendable.isHidden(id(r))).as(tag + " " + r.get("menuName")).isFalse());
        }
        assertThat(call(get("/api/recipes?size=100&tags=เมนูค็อกเทล"), null, null, 200).get("content")).isEmpty();
    }

    /** ค้นหาเพิ่มมื้อไม่เจอเมนูที่ไม่ใช่มื้ออาหาร (เจ้าของตัดสิน 2026-10-22) แต่เปิดหน้ารายละเอียดตรง ๆ ยังได้ */
    @Test
    void searchHidesNonMealButDetailStillShows() throws Exception {
        for (String q : List.of("ชาไทย", "ขนมชั้น", "ค็อกเทล")) {
            call(get("/api/recipes/search?q=" + q), null, null, 200)
                    .forEach(r -> assertThat(recommendable.isHidden(id(r))).as(q + " " + r.get("name")).isFalse());
        }
        UUID hidden = recommendable.hiddenIds().stream().filter(recommendable::isNonMeal).findFirst().orElseThrow();
        JsonNode detail = call(get("/api/recipes/" + hidden), null, null, 200);
        assertThat(detail.get("id").asText()).isEqualTo(hidden.toString());
        assertThat(call(get("/api/recipes/search").param("q", detail.get("displayName").asText()), null, null, 200))
                .noneSatisfy(r -> assertThat(id(r)).isEqualTo(hidden));
    }

    @Test
    void aiChatRefusesDessertAndDrinkRequestsWithoutQuota() throws Exception {
        Session s = register();
        int before = call(get("/api/recommend/ai/config"), s.access(), null, 200).get("remaining").asInt();
        for (String msg : List.of("ขอของหวาน", "แนะนำเครื่องดื่มหน่อย", "อยากได้ค็อกเทล")) {
            JsonNode r = call(post("/api/recommend/ai/chat"), s.access(), Map.of("message", msg, "mode", "new"), 200);
            assertThat(r.get("reply").asText()).as(msg).isEqualTo("ระบบแนะนำเฉพาะเมนูอาหาร ลองบอกว่าอยากกินอาหารแบบไหนดูนะ");
            assertThat(r.get("recipes")).as(msg).isEmpty();
        }
        assertThat(call(get("/api/recommend/ai/config"), s.access(), null, 200).get("remaining").asInt()).isEqualTo(before);
        JsonNode ok = call(post("/api/recommend/ai/chat"), s.access(), Map.of("message", "ขอ 5 เมนูของทอด", "mode", "new"), 200);
        assertThat(ok.get("recipes")).isNotEmpty();
        ok.get("recipes").forEach(r -> assertThat(recommendable.isHidden(id(r))).isFalse());
    }

    @Test
    void analysisRecommendationsExcludeHiddenMenus() throws Exception {
        Session s = register();
        for (List<String> missing : List.of(List.<String>of(), List.of("carb"), List.of("fat"), List.of("vitamin", "mineral"))) {
            List<UUID> picks = recommendations.pick(s.userId(), missing, 100, List.of());
            assertThat(picks).isNotEmpty();
            assertThat(picks).noneMatch(recommendable::isHidden);
        }
    }

    @Test
    void sweetOptionHiddenButSavedValueKeptAndIgnored() throws Exception {
        assertThat(call(get("/api/food-preferences/options"), null, null, 200).get("hidden").get(0).asText()).isEqualTo("sweet");
        Session s = register();
        call(put("/api/users/me/food-preferences"), s.access(), Map.of("preferences", List.of("sweet", "spicy")), 200);
        // pop-up ไม่แสดง "รสหวาน" จึงไม่ส่งมา → ค่าเดิมยังอยู่
        JsonNode saved = call(put("/api/users/me/food-preferences"), s.access(), Map.of("preferences", List.of("noodle")), 200);
        assertThat(saved.get("preferences").toString()).contains("noodle", "sweet").doesNotContain("spicy");
        assertThat(profiles.profileFor(s.userId())).doesNotContainKey("เมนูของหวาน").containsKey("เมนูเส้น");
    }

    // ---------------- helpers ----------------

    record Session(String access, UUID userId) {
    }

    private static UUID id(JsonNode r) {
        return UUID.fromString(r.get("id").asText());
    }

    private Session register() throws Exception {
        String u = PREFIX + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        return new Session(res.get("accessToken").asText(), jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u));
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        req.with(r -> { r.setRemoteAddr(ip); return r; });
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }
}
