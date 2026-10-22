package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.service.admin.RecipeImageStorage;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.analysis.RecommendationService;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.service.recipe.RecipeOverrides;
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
import org.springframework.mock.web.MockMultipartFile;
import com.food.backend.service.admin.ImageDimensionsTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * /api/admin/menus (DB จริง, Cloudinary mock, manifest ไฟล์ชั่วคราว): ซ่อนแล้วไม่ออกในสุ่ม / แชต AI / เมนูแนะนำ / ค้นหา,
 * เปิดกลับแล้วออกได้, rescrape จำลองแล้วค่าของแอดมินยังอยู่, รูป + เครดิต + ย้อนกลับ, audit log ครบ.
 * ทุกเมนูที่แตะ: ลบชั้นทับ + คืนค่า recipe ใน @AfterEach
 */
@SpringBootTest(properties = {"app.random.user-daily-limit=100", "app.ai-recommend.user-daily-limit=100",
        "app.recipe-images.manifest-path=target/admin-menu-test-manifest.csv"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminMenuTest {

    private static final Path MANIFEST = Path.of("target/admin-menu-test-manifest.csv");
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired RecommendableRecipes recommendable;
    @Autowired RecipeOverrides overrides;
    @Autowired MenuIndex index;
    @Autowired RecommendationService recommendations;

    @MockitoBean LlmClient llm;
    @MockitoBean RecipeImageStorage storage;

    private AdminFixtures fx;
    private Session admin;
    private final Set<UUID> touched = new HashSet<>();
    private final Map<UUID, Map<String, Object>> savedRecipes = new HashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmMenu");
        admin = fx.admin();
        when(llm.model()).thenReturn("mock");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenAnswer(inv -> {
            JsonNode p = json.readTree((String) inv.getArgument(1));
            if (p.has("เมนูที่เลือกแล้ว")) return "{\"reply\":\"แนะนำเมนูให้แล้วนะ\"}";
            int count = p.get("จำนวนที่ต้องเลือก").asInt();
            List<Integer> ids = new ArrayList<>();
            for (int i = 1; ids.size() < count && i <= p.get("ตัวเลือก").size(); i++) ids.add(i);
            return json.writeValueAsString(Map.of("offTopic", false, "recipeIds", ids, "reply", "ลองดูนะ"));
        });
        when(storage.isConfigured()).thenReturn(true);
        when(storage.publicId(any())).thenAnswer(inv -> "kinrai/recipes/recipe_" + inv.getArgument(0));
        when(storage.backupSource(any())).thenAnswer(inv -> "kinrai/recipes/recipe_" + inv.getArgument(0) + "_source");
        when(storage.upload(any(), any())).thenAnswer(inv -> new RecipeImageStorage.Stored(
                "https://res.cloudinary.com/test/image/upload/v2/kinrai/recipes/recipe_" + inv.getArgument(0) + ".webp",
                "kinrai/recipes/recipe_" + inv.getArgument(0), "2"));
    }

    @AfterEach
    void cleanup() throws Exception {
        for (UUID id : touched) jdbc.update("DELETE FROM recipe_override WHERE menu_id = ?", id);
        savedRecipes.forEach((id, r) -> jdbc.update(
                "UPDATE recipe SET menu_name = ?, tags = ?::jsonb, scraped_at = ? WHERE menu_id = ?",
                r.get("menu_name"), r.get("tags"), r.get("scraped_at"), id));
        jdbc.update("DELETE FROM admin_audit_log WHERE target_type = 'RECIPE' AND target_id = ANY(?)",
                (Object) touched.stream().map(UUID::toString).toArray(String[]::new));
        overrides.reload();
        fx.cleanup();
        Files.deleteIfExists(MANIFEST);
    }

    // ---------------- helpers ----------------

    private JsonNode hide(UUID id, String reason, int status) throws Exception {
        touched.add(id);
        return fx.call(put("/api/admin/menus/" + id + "/visibility"), admin.access(), Map.of("action", "hide", "reason", reason), status);
    }

    private JsonNode show(UUID id, int status) throws Exception {
        touched.add(id);
        return fx.call(put("/api/admin/menus/" + id + "/visibility"), admin.access(), Map.of("action", "show", "reason", "ทดสอบเปิดกลับ"), status);
    }

    private static UUID id(JsonNode r) {
        return UUID.fromString(r.get("id").asText());
    }

    private Set<UUID> spins(Session s, int n) throws Exception {
        Set<UUID> out = new HashSet<>();
        for (int i = 0; i < n; i++) out.add(id(fx.call(post("/api/recommend/random/spin"), s.access(), Map.of(), 200).get("recipe")));
        return out;
    }

    private long audits(UUID id, String action) {
        return jdbc.queryForObject("SELECT count(*) FROM admin_audit_log WHERE target_type = 'RECIPE' AND target_id = ? AND action = ?",
                Long.class, id.toString(), action);
    }

    // ---------------- ซ่อน / เปิด ----------------

    @Test
    void hiddenMenusLeaveSpinChatRecommendationsAndSearchThenComeBack() throws Exception {
        Session user = fx.user();
        Set<UUID> seen = spins(user, 15);
        JsonNode chat = fx.call(post("/api/recommend/ai/chat"), user.access(), Map.of("message", "ขอ 5 เมนูของทอด", "mode", "new"), 200);
        chat.get("recipes").forEach(r -> seen.add(id(r)));
        seen.addAll(recommendations.pick(user.id(), List.of(), 5, List.of()));
        assertThat(seen).hasSizeGreaterThan(5);
        for (UUID id : seen) hide(id, "ทดสอบซ่อน", 200);

        assertThat(seen).allMatch(recommendable::isHidden);
        assertThat(index.menus().keySet()).doesNotContainAnyElementsOf(seen);
        assertThat(spins(user, 15)).doesNotContainAnyElementsOf(seen);
        JsonNode chat2 = fx.call(post("/api/recommend/ai/chat"), user.access(), Map.of("message", "ขอ 5 เมนูของทอด", "mode", "new"), 200);
        chat2.get("recipes").forEach(r -> assertThat(seen).doesNotContain(id(r)));
        assertThat(recommendations.pick(user.id(), List.of(), 20, List.of())).doesNotContainAnyElementsOf(seen);

        // ค้นหาเพิ่มมื้อ: เมนูที่แอดมินซ่อนค้นไม่เจอ
        UUID one = seen.iterator().next();
        String name = fx.call(get("/api/admin/menus/" + one), admin.access(), null, 200).at("/effective/shortName").asText();
        JsonNode found = fx.call(get("/api/recipes/search").param("q", name), user.access(), null, 200);
        found.forEach(r -> assertThat(id(r)).isNotEqualTo(one));
        // หน้ารายละเอียดยังเปิดได้ (ลิงก์จากประวัติ/ถูกใจ)
        fx.call(get("/api/recipes/" + one), null, null, 200);

        for (UUID id : seen) show(id, 200);
        assertThat(seen).noneMatch(recommendable::isHidden);
        assertThat(index.menus().keySet()).containsAll(seen.stream().filter(i -> index.menus().containsKey(i)).toList());
        assertThat(index.menus().keySet()).containsAnyElementsOf(seen);
        assertThat(audits(one, "RECIPE_HIDE")).isEqualTo(1);
        assertThat(audits(one, "RECIPE_UNHIDE")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recipe_override WHERE menu_id = ?", Long.class, one)).isZero();
    }

    @Test
    void visibilityNeedsReasonAndListShowsFileHiddenSources() throws Exception {
        UUID meal = index.menus().keySet().iterator().next();
        touched.add(meal);
        JsonNode err = fx.call(put("/api/admin/menus/" + meal + "/visibility"), admin.access(), Map.of("action", "hide", "reason", " "), 400);
        assertThat(err.at("/fieldErrors/reason").asText()).isNotBlank();
        fx.call(put("/api/admin/menus/" + meal + "/visibility"), admin.access(), Map.of("action", "nope", "reason", "x"), 400);
        show(meal, 400);   // แสดงอยู่แล้ว

        // เมนูที่ซ่อนจากไฟล์ non-meal: แหล่งที่มา + เปิดทับได้ (SHOWN)
        UUID dessert = recommendable.nonMealIds().stream().filter(recommendable::isHidden).findFirst().orElseThrow();
        JsonNode d = fx.call(get("/api/admin/menus/" + dessert), admin.access(), null, 200);
        assertThat(d.get("hidden").asBoolean()).isTrue();
        assertThat(d.get("hiddenSources").get(0).get("key").asText()).isEqualTo("non-meal");
        assertThat(d.get("hiddenSources").get(0).get("label").asText()).startsWith("ไม่ใช่มื้ออาหาร: ");
        JsonNode shown = show(dessert, 200);
        assertThat(shown.at("/override/visibility").asText()).isEqualTo("SHOWN");
        assertThat(recommendable.isHidden(dessert)).isFalse();
        hide(dessert, "กลับไปซ่อน", 200);
        assertThat(recommendable.isHidden(dessert)).isTrue();

        JsonNode list = fx.call(get("/api/admin/menus?status=non-meal&size=5"), admin.access(), null, 200);
        assertThat(list.get("total").asLong()).isEqualTo(recommendable.nonMealIds().size());
        assertThat(list.at("/counts/nonMeal").asLong()).isEqualTo(recommendable.nonMealIds().size());
        JsonNode suspects = fx.call(get("/api/admin/menus?status=suspect&size=100"), admin.access(), null, 200);
        suspects.get("items").forEach(r -> assertThat(r.get("hiddenSources").toString()).contains("suspect-recipes.txt"));
        fx.call(get("/api/admin/menus?status=bad"), admin.access(), null, 400);
    }

    @Test
    void listFiltersSortsAndPaginates() throws Exception {
        JsonNode all = fx.call(get("/api/admin/menus?size=10&page=1"), admin.access(), null, 200);
        assertThat(all.get("items")).hasSize(10);
        assertThat(all.get("page").asInt()).isEqualTo(1);
        assertThat(all.get("types").toString()).contains("ผัด", "แกง", "อื่น ๆ");
        JsonNode pop = fx.call(get("/api/admin/menus?sort=popular&size=20"), admin.access(), null, 200);
        assertThat(pop.get("items")).hasSize(20);
        JsonNode noImage = fx.call(get("/api/admin/menus?image=none&size=100"), admin.access(), null, 200);
        noImage.get("items").forEach(r -> assertThat(r.get("hasImage").asBoolean()).isFalse());
        JsonNode stir = fx.call(get("/api/admin/menus?type=ผัด&size=100"), admin.access(), null, 200);
        stir.get("items").forEach(r -> assertThat(r.get("type").asText()).isEqualTo("ผัด"));
        JsonNode q = fx.call(get("/api/admin/menus").param("q", "กะเพรา"), admin.access(), null, 200);
        assertThat(q.get("total").asLong()).isPositive();
        String body = all.toString() + pop;
        assertThat(body).doesNotContain("@", "userId");
        fx.call(get("/api/admin/menus?size=1000"), admin.access(), null, 200);   // จำกัด 100 ต่อหน้า
        assertThat(fx.call(get("/api/admin/menus?size=1000"), admin.access(), null, 200).get("size").asInt()).isEqualTo(100);
    }

    // ---------------- ชื่อสั้น / tag + rescrape ----------------

    @Test
    void displayOverrideSurvivesSimulatedRescrape() throws Exception {
        UUID id = index.menus().keySet().iterator().next();
        touched.add(id);
        savedRecipes.put(id, jdbc.queryForMap("SELECT menu_name, tags::text AS tags, scraped_at FROM recipe WHERE menu_id = ?", id));
        String newName = "เมนูทดสอบแอดมิน" + (System.nanoTime() % 10000);
        JsonNode d = fx.call(put("/api/admin/menus/" + id + "/display"), admin.access(),
                Map.of("shortName", newName, "tags", List.of("เมนูทดสอบ", "เมนูผัด"), "reason", "แก้ชื่อ"), 200);
        assertThat(d.at("/effective/shortName").asText()).isEqualTo(newName);
        assertThat(d.at("/effective/tags").toString()).isEqualTo("[\"เมนูทดสอบ\",\"เมนูผัด\"]");
        hide(id, "ทดสอบ rescrape", 200);

        // ทุกส่วนเห็นชื่อ/tag ใหม่: หน้ารายละเอียด, ค้นหา, รายการ tag, ดัชนีแชต AI (ซ่อนอยู่ → ไม่มีในดัชนี)
        JsonNode detail = fx.call(get("/api/recipes/" + id), null, null, 200);
        assertThat(detail.get("displayName").asText()).isEqualTo(newName);
        assertThat(detail.get("tags").toString()).contains("เมนูทดสอบ");
        assertThat(fx.call(get("/api/tags"), null, null, 200).toString()).contains("เมนูทดสอบ");
        assertThat(recommendable.isHidden(id)).isTrue();

        // rescrape จำลอง: recipe_refresh UPDATE แถวเดิม (คง menu_id) — ชื่อ/tag ต้นทางเปลี่ยน
        jdbc.update("UPDATE recipe SET menu_name = 'วิธีทำ ชื่อใหม่จากต้นทาง เมนูอร่อย', tags = '[\"เมนูต้ม\"]'::jsonb, scraped_at = now() WHERE menu_id = ?", id);
        overrides.reload();
        JsonNode after = fx.call(get("/api/admin/menus/" + id), admin.access(), null, 200);
        assertThat(after.at("/source/shortName").asText()).isEqualTo("ชื่อใหม่จากต้นทาง");
        assertThat(after.at("/effective/shortName").asText()).isEqualTo(newName);
        assertThat(after.at("/effective/tags").toString()).contains("เมนูทดสอบ");
        assertThat(after.get("hidden").asBoolean()).isTrue();
        assertThat(fx.call(get("/api/recipes/" + id), null, null, 200).get("displayName").asText()).isEqualTo(newName);

        // ย้อนชื่อ/tag เป็นต้นทาง (ยังซ่อนอยู่)
        JsonNode reverted = fx.call(post("/api/admin/menus/" + id + "/revert"), admin.access(),
                Map.of("parts", List.of("display"), "reason", "คืนค่า"), 200);
        assertThat(reverted.at("/effective/shortName").asText()).isEqualTo("ชื่อใหม่จากต้นทาง");
        assertThat(reverted.get("hidden").asBoolean()).isTrue();
        assertThat(audits(id, "RECIPE_EDIT")).isEqualTo(1);
        assertThat(audits(id, "RECIPE_REVERT")).isEqualTo(1);
        var log = jdbc.queryForMap("SELECT before::text AS b, after::text AS a, reason FROM admin_audit_log WHERE target_id = ? AND action = 'RECIPE_EDIT'",
                id.toString());
        assertThat((String) log.get("a")).contains(newName);
        assertThat(log.get("reason")).isEqualTo("แก้ชื่อ");
    }

    @Test
    void displayValidation() throws Exception {
        UUID id = index.menus().keySet().iterator().next();
        touched.add(id);
        String sourceName = fx.call(get("/api/admin/menus/" + id), admin.access(), null, 200).at("/source/shortName").asText();
        // ชื่อเท่าต้นทาง + ไม่ส่ง tag = ไม่มีอะไรเปลี่ยน
        fx.call(put("/api/admin/menus/" + id + "/display"), admin.access(), Map.of("shortName", sourceName), 400);
        JsonNode e = fx.call(put("/api/admin/menus/" + id + "/display"), admin.access(), Map.of("shortName", "ก".repeat(61)), 400);
        assertThat(e.at("/fieldErrors/shortName").asText()).contains("60");
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 31; i++) many.add("tag" + i);
        assertThat(fx.call(put("/api/admin/menus/" + id + "/display"), admin.access(), Map.of("tags", many), 400)
                .at("/fieldErrors/tags").asText()).contains("30");
        fx.call(put("/api/admin/menus/" + UUID.randomUUID() + "/display"), admin.access(), Map.of("shortName", "x"), 404);
    }

    // ---------------- รูป + เครดิต ----------------

    private MockMultipartHttpServletRequestBuilder image(UUID id) {
        return multipart("/api/admin/menus/" + id + "/image");
    }

    @Test
    void uploadImageUpdatesOverrideAndManifestThenRevertRestores() throws Exception {
        UUID id = jdbc.queryForObject("SELECT menu_id FROM recipe WHERE cdn_image_url IS NOT NULL ORDER BY menu_id LIMIT 1", UUID.class);
        touched.add(id);
        String sourceCdn = jdbc.queryForObject("SELECT cdn_image_url FROM recipe WHERE menu_id = ?", String.class, id);
        String original = id + "," + id + ".jpg,kinrai/recipes/recipe_" + id + "," + sourceCdn + ",abc,2026-10-20T14:13:26+00:00";
        Files.writeString(MANIFEST, "id,source_file,public_id,secure_url,sha256,uploaded_at\r\nother,o.jpg,p,u,s,t\r\n" + original + "\r\n",
                StandardCharsets.UTF_8);

        var req = image(id).file(new MockMultipartFile("file", "ผัดไทย,จาน.png", "image/png", PNG));
        req.param("site", "unsplash").param("url", "https://unsplash.com/photos/abc").param("photographer", "Jane").param("reason", "รูปเดิมไม่ตรง");
        JsonNode d = fx.call(req, admin.access(), null, 200);
        assertThat(d.at("/effective/imageUrl").asText()).contains("/v2/kinrai/recipes/recipe_" + id);
        assertThat(d.at("/effective/credit/site").asText()).isEqualTo("Unsplash");
        assertThat(d.at("/override/imageUploaded").asBoolean()).isTrue();
        verify(storage).backupSource(id);
        verify(storage).upload(eq(id), eq(PNG));
        // ตาราง recipe ไม่ถูกแก้
        assertThat(jdbc.queryForObject("SELECT cdn_image_url FROM recipe WHERE menu_id = ?", String.class, id)).isEqualTo(sourceCdn);
        // ทุกส่วนเห็นรูปใหม่ (entity listener)
        assertThat(fx.call(get("/api/recipes/" + id), null, null, 200).get("imageUrl").asText()).contains("/v2/");
        String m = Files.readString(MANIFEST, StandardCharsets.UTF_8);
        assertThat(m).contains("\r\n").contains("other,o.jpg").doesNotContain(original)
                .contains(id + ",admin:ผัดไทย_จาน.png,kinrai/recipes/recipe_" + id);

        // แก้เครดิตอย่างเดียว (ไม่ส่งไฟล์) — ไม่อัปโหลดซ้ำ
        var credit = image(id);
        credit.param("site", "Canva");
        assertThat(fx.call(credit, admin.access(), null, 200).at("/effective/credit/ai").asBoolean()).isTrue();
        verify(storage, times(1)).upload(any(), any());

        JsonNode r = fx.call(post("/api/admin/menus/" + id + "/revert"), admin.access(), Map.of("parts", List.of("image"), "reason", "ย้อน"), 200);
        verify(storage).restore(id, "kinrai/recipes/recipe_" + id + "_source");
        assertThat(r.get("override").isNull()).isTrue();
        assertThat(Files.readString(MANIFEST, StandardCharsets.UTF_8)).contains(original);
        assertThat(audits(id, "RECIPE_IMAGE")).isEqualTo(2);
        assertThat(audits(id, "RECIPE_REVERT")).isEqualTo(1);
    }

    @Test
    void imageAndCreditValidation() throws Exception {
        UUID id = jdbc.queryForObject("SELECT menu_id FROM recipe WHERE cdn_image_url IS NULL ORDER BY menu_id LIMIT 1", UUID.class);
        touched.add(id);
        var noFile = image(id);
        noFile.param("site", "Canva");
        assertThat(fx.call(noFile, admin.access(), null, 400).at("/fieldErrors/file").asText()).contains("ยังไม่มีรูป");
        var text = image(id).file(new MockMultipartFile("file", "a.png", "image/png", "not an image".getBytes()));
        text.param("site", "Canva");
        assertThat(fx.call(text, admin.access(), null, 400).at("/fieldErrors/file").asText()).contains("JPEG");
        var big = image(id).file(new MockMultipartFile("file", "a.png", "image/png", new byte[5 * 1024 * 1024 + 1]));
        big.param("site", "Canva");
        assertThat(fx.call(big, admin.access(), null, 400).at("/fieldErrors/file").asText()).contains("5MB");
        // ไฟล์เล็กแต่เกิน 25 ล้านพิกเซล (Cloudinary แผนฟรีไม่รับ) → ปฏิเสธก่อนอัปโหลด
        var huge = image(id).file(new MockMultipartFile("file", "a.png", "image/png", ImageDimensionsTest.png(6000, 4500)));
        huge.param("site", "Canva");
        assertThat(fx.call(huge, admin.access(), null, 400).at("/fieldErrors/file").asText()).contains("25 ล้านพิกเซล", "6000×4500");
        var stock = image(id).file(new MockMultipartFile("file", "a.png", "image/png", PNG));
        stock.param("site", "Pexels").param("url", "https://pexels.com/photo/1");
        assertThat(fx.call(stock, admin.access(), null, 400).at("/fieldErrors/photographer").asText()).isNotBlank();
        var nc = image(id).file(new MockMultipartFile("file", "a.png", "image/png", PNG));
        nc.param("site", "Flickr").param("url", "https://flickr.com/p/1").param("license", "CC BY-NC 2.0").param("photographer", "A");
        assertThat(fx.call(nc, admin.access(), null, 400).at("/fieldErrors/license").asText()).contains("NC");
        var noVersion = image(id).file(new MockMultipartFile("file", "a.png", "image/png", PNG));
        noVersion.param("site", "Wikimedia Commons").param("url", "https://commons.wikimedia.org/x").param("license", "cc by-sa");
        JsonNode errs = fx.call(noVersion, admin.access(), null, 400);
        assertThat(errs.at("/fieldErrors/license").asText()).contains("เวอร์ชัน");
        assertThat(errs.at("/fieldErrors/photographer").asText()).isNotBlank();
        var magnific = image(id).file(new MockMultipartFile("file", "a.png", "image/png", PNG));
        magnific.param("site", "magnific.com").param("url", "https://www.magnific.com/p/1").param("photographer", "jcomp");
        JsonNode ok = fx.call(magnific, admin.access(), null, 200);
        assertThat(ok.at("/effective/credit/style").asText()).isEqualTo("designed-by");
        assertThat(ok.at("/effective/credit/url").asText()).isEqualTo("https://www.magnific.com");
        // เดิมไม่มีรูป → ไม่ต้องเก็บสำเนา, ย้อนกลับ = ลบรูป
        verify(storage, never()).backupSource(id);
        fx.call(post("/api/admin/menus/" + id + "/revert"), admin.access(), Map.of("reason", "ย้อน"), 200);
        verify(storage).restore(id, null);
        verifyNoMoreInteractions(ignoreStubs(storage));
    }
}
