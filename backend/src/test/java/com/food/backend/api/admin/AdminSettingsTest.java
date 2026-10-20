package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.service.admin.AppSettings;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.recipe.RecommendableRecipes;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * /api/admin/settings: แก้โควตาแล้วมีผลทันที (ไม่ต้อง restart), ค่าผิดช่วง 400, สวิตช์/ประเภทเมนูที่ไม่ใช่มื้ออาหาร, คืนค่าเริ่มต้น,
 * audit log, ไฟล์กฎแสดงอย่างเดียว. ลบแถว app_setting ทุกครั้งหลังเทสต์ (ค่าจริงไม่เปลี่ยน)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminSettingsTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired AppSettings settings;
    @Autowired RecommendableRecipes recommendable;
    @Autowired MenuIndex index;

    private AdminFixtures fx;
    private Session admin;
    private Map<String, String> before;

    @BeforeEach
    void setUp() throws Exception {
        before = new HashMap<>();
        jdbc.query("SELECT key, value::text FROM app_setting", rs -> { before.put(rs.getString(1), rs.getString(2)); });
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmSet");
        admin = fx.admin();
    }

    @AfterEach
    void cleanup() {
        // คืนค่าตั้งก่อนเทสต์ (ปกติไม่มีแถว)
        jdbc.update("DELETE FROM app_setting");
        before.forEach((k, v) -> jdbc.update("INSERT INTO app_setting (key, value) VALUES (?, ?::jsonb)", k, v));
        jdbc.update("DELETE FROM admin_audit_log WHERE target_type = 'SETTING' AND admin_id = ?", admin.id());
        settings.reload();
        fx.cleanup();
    }

    private JsonNode put(Map<String, Object> values, int status) throws Exception {
        return fx.call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/settings"),
                admin.access(), Map.of("values", values, "reason", "ทดสอบ"), status);
    }

    private JsonNode setting(JsonNode view, String key) {
        for (JsonNode s : view.get("settings")) if (s.at("/definition/key").asText().equals(key)) return s;
        throw new AssertionError(key);
    }

    @Test
    void listsSettingsWithDefaultsAndReadOnlyRules() throws Exception {
        JsonNode v = fx.call(get("/api/admin/settings"), admin.access(), null, 200);
        assertThat(v.get("settings")).hasSize(6);
        JsonNode user = setting(v, AppSettings.RANDOM_USER);
        assertThat(user.get("defaultValue").asInt()).isEqualTo(5);
        assertThat(user.at("/definition/min").asInt()).isEqualTo(1);
        assertThat(user.at("/definition/max").asInt()).isEqualTo(100);
        assertThat(setting(v, AppSettings.NON_MEAL_CATEGORIES).at("/definition/options").toString())
                .contains("ของหวาน", "เครื่องดื่ม", "ค็อกเทล", "ขนมขบเคี้ยว");
        assertThat(v.get("readOnly")).hasSize(2);
        assertThat(v.at("/readOnly/0/name").asText()).isEqualTo("analysis-rules.yml");
        assertThat(v.at("/readOnly/0/content").asText()).contains("levels:");
        assertThat(v.at("/readOnly/1/content").asText()).contains("allergens");
        // แก้ไฟล์กฎผ่านเว็บไม่ได้ — ไม่มีค่าตั้งชื่อนี้
        assertThat(put(Map.of("analysis-rules.yml", "x"), 400).toString()).contains("ไม่มีค่าตั้งนี้");
    }

    @Test
    void spinQuotaChangeAppliesImmediatelyAndResets() throws Exception {
        Session u = fx.user();
        put(Map.of(AppSettings.RANDOM_USER, 2), 200);
        assertThat(fx.call(get("/api/recommend/random/quota"), u.access(), null, 200).get("limit").asInt()).isEqualTo(2);
        fx.call(post("/api/recommend/random/spin"), u.access(), Map.of(), 200);
        fx.call(post("/api/recommend/random/spin"), u.access(), Map.of(), 200);
        fx.call(post("/api/recommend/random/spin"), u.access(), Map.of(), 429);
        put(Map.of(AppSettings.RANDOM_USER, 3), 200);
        fx.call(post("/api/recommend/random/spin"), u.access(), Map.of(), 200);

        JsonNode r = fx.call(post("/api/admin/settings/reset"), admin.access(), Map.of("keys", List.of(AppSettings.RANDOM_USER), "reason", "คืน"), 200);
        assertThat(setting(r, AppSettings.RANDOM_USER).get("value").asInt()).isEqualTo(5);
        assertThat(setting(r, AppSettings.RANDOM_USER).get("overridden").asBoolean()).isFalse();
        assertThat(fx.call(get("/api/recommend/random/quota"), u.access(), null, 200).get("limit").asInt()).isEqualTo(5);
        var actions = jdbc.queryForList("SELECT action FROM admin_audit_log WHERE target_type = 'SETTING' AND admin_id = ? ORDER BY id",
                String.class, admin.id());
        assertThat(actions).containsExactly("SETTING_UPDATE", "SETTING_UPDATE", "SETTING_RESET");
        var log = jdbc.queryForMap("SELECT before->>'value' AS b, after->>'value' AS a FROM admin_audit_log WHERE admin_id = ? "
                + "AND target_type = 'SETTING' ORDER BY id LIMIT 1", admin.id());
        assertThat(log.get("b")).isEqualTo("5");
        assertThat(log.get("a")).isEqualTo("2");
    }

    @Test
    void aiQuotaChangeAppliesImmediately() throws Exception {
        Session u = fx.user();
        put(Map.of(AppSettings.AI_USER, 7, AppSettings.AI_GUEST, 2), 200);
        JsonNode c = fx.call(get("/api/recommend/ai/config"), u.access(), null, 200);
        assertThat(c.toString()).contains("7");
        assertThat(settings.aiGuestLimit()).isEqualTo(2);
    }

    @Test
    void invalidValuesAre400AndNothingIsSaved() throws Exception {
        for (Object bad : List.of(0, 101, "abc", 1.5, -3)) {
            JsonNode e = put(Map.of(AppSettings.RANDOM_GUEST, bad), 400);
            assertThat(e.at("/fieldErrors/" + AppSettings.RANDOM_GUEST.replace("/", "~1")).asText()).contains("1–100");
        }
        put(Map.of(AppSettings.NON_MEAL_EXCLUDE, "yes"), 400);
        put(Map.of(AppSettings.NON_MEAL_CATEGORIES, List.of("ไม่มีประเภทนี้")), 400);
        // ค่าหนึ่งผิด → ไม่บันทึกค่าอื่นที่ถูกด้วย
        put(Map.of(AppSettings.RANDOM_USER, 9, AppSettings.AI_USER, 500), 400);
        assertThat(settings.randomUserLimit()).isEqualTo(5);
        put(Map.of(AppSettings.RANDOM_USER, 5), 400);   // เท่าเดิม = ไม่มีการเปลี่ยนแปลง
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_setting", Long.class)).isEqualTo(before.size());
    }

    @Test
    void nonMealSwitchAndCategoriesApplyImmediately() throws Exception {
        UUID cocktail = recommendable.nonMealIds().stream().filter(id -> "ค็อกเทล".equals(recommendable.nonMealCategory(id)))
                .filter(id -> !recommendable.suspects().isExcluded(id)).findFirst().orElseThrow();
        UUID dessert = recommendable.nonMealIds().stream().filter(id -> "ของหวาน".equals(recommendable.nonMealCategory(id)))
                .filter(id -> !recommendable.suspects().isExcluded(id)).findFirst().orElseThrow();
        assertThat(recommendable.isHidden(dessert)).isTrue();

        put(Map.of(AppSettings.NON_MEAL_CATEGORIES, List.of("ค็อกเทล")), 200);
        assertThat(recommendable.isHidden(cocktail)).isTrue();
        assertThat(recommendable.isHidden(dessert)).isFalse();
        assertThat(recommendable.hiddenIds()).contains(cocktail).doesNotContain(dessert);

        put(Map.of(AppSettings.NON_MEAL_EXCLUDE, false), 200);
        assertThat(recommendable.isHidden(cocktail)).isFalse();
        assertThat(recommendable.nonMealExcluded()).isFalse();
        assertThat(recommendable.hiddenPreferences()).isEmpty();      // ตัวเลือก "รสหวาน" กลับมาใน pop-up
        assertThat(fx.call(get("/api/food-preferences/options"), null, null, 200).get("hidden")).isEmpty();
        if (recommendable.isNonMeal(dessert)) {
            // ดัชนีแชต AI ถูกล้างแล้วสร้างใหม่ (เมนูที่มีรูปต้นทางกลับเข้ามา)
            assertThat(index.menus().keySet()).containsAnyElementsOf(recommendable.nonMealIds());
        }

        fx.call(post("/api/admin/settings/reset"), admin.access(), Map.of("reason", "คืนทั้งหมด"), 200);
        assertThat(recommendable.isHidden(dessert)).isTrue();
        assertThat(recommendable.isHidden(cocktail)).isTrue();
        fx.call(post("/api/admin/settings/reset"), admin.access(), Map.of("reason", "ซ้ำ"), 400);
    }
}
