package com.food.backend.api.browse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * รูปเมนูของเรา (V18 recipe.cdn_image_url / image_credit): API คืนรูปจาก Cloudinary (ย่อตามขนาด) เมื่อมี และ null เมื่อไม่มี
 * (ไม่คืนรูป aroifin แล้ว). ใส่ค่าให้ 1 เมนูชั่วคราว แล้วคืนค่าเดิมหลังทุกเทสต์.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class RecipeCdnImageTest {

    private static final String CDN = "https://res.cloudinary.com/demo/image/upload/v1760000000/kinrai/recipes/recipe_test.webp";
    private static final String CREDIT = "{\"site\":\"Pexels\",\"photographer\":\"Somchai Test\",\"url\":\"https://www.pexels.com/photo/123/\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private String withImage;
    private String without;
    private final Map<String, Map<String, Object>> saved = new java.util.HashMap<>();

    /** 2 เมนูใดก็ได้ (มีรูปจริงบน Cloudinary แล้วหรือยังก็ได้) — ตั้งค่าเองในเทสต์ แล้วคืนค่าเดิมทั้งสองเมนูตอนจบ */
    @BeforeEach
    void pick() {
        List<String> ids = jdbc.queryForList("""
                SELECT menu_id::text FROM recipe WHERE menu_name LIKE '%ต้มยำ%' ORDER BY menu_id LIMIT 2""", String.class);
        withImage = ids.get(0);
        without = ids.get(1);
        for (String id : ids) {
            saved.put(id, jdbc.queryForMap("SELECT cdn_image_url, image_credit::text AS credit FROM recipe WHERE menu_id = ?::uuid", id));
        }
        jdbc.update("UPDATE recipe SET cdn_image_url = ?, image_credit = ?::jsonb WHERE menu_id = ?::uuid", CDN, CREDIT, withImage);
        jdbc.update("UPDATE recipe SET cdn_image_url = NULL, image_credit = NULL WHERE menu_id = ?::uuid", without);
    }

    @AfterEach
    void restore() {
        saved.forEach((id, s) -> jdbc.update("UPDATE recipe SET cdn_image_url = ?, image_credit = ?::jsonb WHERE menu_id = ?::uuid",
                s.get("cdn_image_url"), s.get("credit"), id));
    }

    private JsonNode getJson(String url) throws Exception {
        return json.readTree(mvc.perform(get(url)).andReturn().getResponse().getContentAsString());
    }

    @Test
    void detail_returnsCdnImageSizedForDetail_withCredit_andSourceUrl() throws Exception {
        JsonNode d = getJson("/api/recipes/" + withImage);
        assertThat(d.get("imageUrl").asText())
                .isEqualTo("https://res.cloudinary.com/demo/image/upload/c_limit,w_1200,f_auto,q_auto/v1760000000/kinrai/recipes/recipe_test.webp");
        assertThat(d.get("imageCredit").get("site").asText()).isEqualTo("Pexels");
        assertThat(d.get("imageCredit").get("photographer").asText()).isEqualTo("Somchai Test");
        assertThat(d.get("imageCredit").get("url").asText()).isEqualTo("https://www.pexels.com/photo/123/");
        assertThat(d.get("imageCredit").get("ai").asBoolean()).isFalse();
        assertThat(d.get("imageCredit").get("license").isNull()).isTrue();     // Unsplash/Pixabay/Pexels: ใบอนุญาตของเว็บเอง
        assertThat(d.get("sourceUrl").asText()).startsWith("https://aroifin.com/");
    }

    @Test
    void detail_aiImage_creditIsToolOnly() throws Exception {
        jdbc.update("UPDATE recipe SET image_credit = '{\"site\":\"Canva\",\"ai\":true}'::jsonb WHERE menu_id = ?::uuid", withImage);
        JsonNode c = getJson("/api/recipes/" + withImage).get("imageCredit");
        assertThat(c.get("site").asText()).isEqualTo("Canva");
        assertThat(c.get("ai").asBoolean()).isTrue();
        assertThat(c.get("photographer").isNull()).isTrue();
        assertThat(c.get("url").isNull()).isTrue();
        assertThat(getJson("/api/recipes/" + withImage + "").get("imageUrl").asText()).contains("res.cloudinary.com");
    }

    @Test
    void detail_otherSite_licenseAndOptionalPhotographer() throws Exception {
        jdbc.update("UPDATE recipe SET image_credit = '{\"site\":\"PxHere\",\"url\":\"https://pxhere.com/th/photo/1\",\"license\":\"CC0\"}'::jsonb "
                + "WHERE menu_id = ?::uuid", withImage);
        JsonNode c = getJson("/api/recipes/" + withImage).get("imageCredit");
        assertThat(c.get("site").asText()).isEqualTo("PxHere");
        assertThat(c.get("license").asText()).isEqualTo("CC0");
        assertThat(c.get("photographer").isNull()).isTrue();
        assertThat(c.get("url").asText()).isEqualTo("https://pxhere.com/th/photo/1");
        assertThat(c.get("ai").asBoolean()).isFalse();
        assertThat(c.get("style").isNull()).isTrue();
        assertThat(c.get("licenseUrl").isNull()).isTrue();                     // CC0 ไม่มีลิงก์ใบอนุญาต
    }

    @Test
    void detail_ccBySa_licenseUrlByVersion() throws Exception {
        jdbc.update("UPDATE recipe SET image_credit = '{\"site\":\"Wikimedia Commons\",\"url\":\"https://commons.wikimedia.org/wiki/File:x.jpg\","
                + "\"license\":\"CC BY-SA 4.0\",\"photographer\":\"Bo\"}'::jsonb WHERE menu_id = ?::uuid", withImage);
        JsonNode c = getJson("/api/recipes/" + withImage).get("imageCredit");
        assertThat(c.get("license").asText()).isEqualTo("CC BY-SA 4.0");
        assertThat(c.get("licenseUrl").asText()).isEqualTo("https://creativecommons.org/licenses/by-sa/4.0/");
        assertThat(c.get("url").asText()).isEqualTo("https://commons.wikimedia.org/wiki/File:x.jpg");
    }

    @Test
    void detail_magnific_designedByStyle_linksHomePage() throws Exception {
        jdbc.update("UPDATE recipe SET image_credit = '{\"site\":\"Magnific.com\",\"photographer\":\"jcomp\",\"url\":\"https://www.magnific.com\","
                + "\"page\":\"https://www.magnific.com/th/p_1.htm\",\"style\":\"designed-by\"}'::jsonb WHERE menu_id = ?::uuid", withImage);
        JsonNode c = getJson("/api/recipes/" + withImage).get("imageCredit");
        assertThat(c.get("style").asText()).isEqualTo("designed-by");
        assertThat(c.get("site").asText()).isEqualTo("Magnific.com");
        assertThat(c.get("photographer").asText()).isEqualTo("jcomp");
        assertThat(c.get("url").asText()).isEqualTo("https://www.magnific.com");
        assertThat(c.get("license").isNull()).isTrue();

        // ไม่มีชื่อผู้สร้าง → เครดิตตามใบอนุญาตไม่ครบ ไม่แสดง
        jdbc.update("UPDATE recipe SET image_credit = '{\"site\":\"Freepik.com\",\"url\":\"https://www.freepik.com\",\"style\":\"designed-by\"}'::jsonb "
                + "WHERE menu_id = ?::uuid", withImage);
        assertThat(getJson("/api/recipes/" + withImage).get("imageCredit").isNull()).isTrue();
    }

    @Test
    void detail_withoutOwnImage_isNull_neverAroifin() throws Exception {
        JsonNode d = getJson("/api/recipes/" + without);
        assertThat(d.get("imageUrl").isNull()).isTrue();
        assertThat(d.get("imageCredit").isNull()).isTrue();
        assertThat(d.toString()).doesNotContain("wp-content");   // รูปบทความ aroifin ไม่หลุดออกมา
    }

    @Test
    void searchAndList_useCardSize() throws Exception {
        JsonNode items = getJson("/api/recipes/search?q=ต้มยำ");
        boolean found = false;
        for (JsonNode it : items) {
            if (it.get("id").asText().equals(withImage)) {
                found = true;
                assertThat(it.get("imageUrl").asText()).contains("/image/upload/c_limit,w_600,f_auto,q_auto/");
            } else {
                // เมนูอื่น: ไม่มีรูปของเรา → null, มี (อัปโหลดจริงแล้ว) → ขนาดการ์ดจาก Cloudinary — ไม่ใช่รูป aroifin
                JsonNode url = it.get("imageUrl");
                assertThat(url.isNull() || url.asText().contains("/image/upload/c_limit,w_600,f_auto,q_auto/"))
                        .as("%s → %s", it.get("id").asText(), url).isTrue();
            }
        }
        assertThat(found).isTrue();
        JsonNode page = getJson("/api/recipes?search=ต้มยำ&size=50");
        for (JsonNode it : page.get("content")) {
            String img = it.get("imageUrl").isNull() ? null : it.get("imageUrl").asText();
            if (it.get("id").asText().equals(withImage)) assertThat(img).contains("w_600");
            else if (img != null) assertThat(img).contains("/image/upload/c_limit,w_600,f_auto,q_auto/");
        }
    }
}
