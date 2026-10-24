package com.food.backend.api.browse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AiRecommendProperties;
import com.food.backend.service.airecommend.ConditionParser;
import com.food.backend.service.airecommend.Conditions;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.airecommend.PoolBuilder;
import com.food.backend.service.recipe.RecipeOverrides;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * แท็บหน้าแรก (2026-10-24): "เมนูอาหารไทย" = tag เมนูผัด ตัดเมนูที่มี tag อาหารต่างชาติ (excludeTags, อ่าน tag ที่แอดมิน/สคริปต์ทับด้วย);
 * เอา tag ออกผ่าน recipe_override แล้วเมนูยังค้นหาเจอ; แชต AI "ขอเมนูผัด" ยังได้ข้าวผัดกิมจิ (tag เมนูผัดไม่ได้ถูกเอาออก).
 * ชั้นทับที่ใส่ในเทสต์ลบคืนทุกครั้ง; DB ที่รันไฟล์แก้ tag (database/fixes/2026-10-24_home_tab_tags.sql) แล้วมีชั้นทับอยู่ก่อน
 * → ไม่ใส่ซ้ำ ตรวจผลอย่างเดียว (ไม่ลบชั้นทับเดิม)
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class HomeTabTagsTest {

    static final String THAI_TAB_EXCLUDE = "อาหารเกาหลี,อาหารญี่ปุ่น,อาหารฝรั่ง,อาหารเม็กซิกัน";
    static final String TACO = "5360f5e9-cf42-4215-957e-8d964d9e6e7b";
    static final String OXTAIL_SOUP = "cc4abb63-2c1f-4638-a481-87b247e6d3a9";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired RecipeOverrides overrides;
    @Autowired MenuIndex index;
    @Autowired AiRecommendProperties props;

    private final List<String> inserted = new ArrayList<>();

    @AfterEach
    void cleanup() {
        inserted.forEach(id -> jdbc.update("DELETE FROM recipe_override WHERE menu_id = ?::uuid", id));
        overrides.reload();
    }

    /** ชั้นทับแค่ tag (เหมือนไฟล์ database/fixes/2026-10-24_home_tab_tags.sql) — ข้ามถ้าเมนูนี้มี override อยู่แล้ว */
    private void overrideTags(String id, String tagsJson) {
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM recipe_override WHERE menu_id = ?::uuid", Integer.class, id);
        assertThat(existing).as("ฐานข้อมูลเทสต์มี override ของเมนูนี้อยู่แล้ว").isZero();
        jdbc.update("INSERT INTO recipe_override (menu_id, tags, updated_at) VALUES (?::uuid, ?::jsonb, now())", id, tagsJson);
        inserted.add(id);
        overrides.reload();
    }

    private boolean hasOverride(String id) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM recipe_override WHERE menu_id = ?::uuid", Integer.class, id);
        return n != null && n > 0;
    }

    private String sourceTagsWithout(String id, String tag) {
        return jdbc.queryForObject("""
                SELECT coalesce(jsonb_agg(e ORDER BY i), '[]'::jsonb)::text
                FROM recipe r, jsonb_array_elements_text(r.tags) WITH ORDINALITY x(e, i)
                WHERE r.menu_id = ?::uuid AND e <> ?""", String.class, id, tag);
    }

    private String sourceTagsWith(String id, String tag) {
        return jdbc.queryForObject("SELECT (tags || to_jsonb(?::text))::text FROM recipe WHERE menu_id = ?::uuid", String.class, tag, id);
    }

    /** ทุกหน้าของ /api/recipes → id ทั้งหมด */
    private Set<String> ids(String query) throws Exception {
        Set<String> out = new HashSet<>();
        for (int page = 0; page < 20; page++) {
            JsonNode r = json.readTree(mvc.perform(get("/api/recipes?size=100&page=" + page + "&" + query))
                    .andReturn().getResponse().getContentAsString());
            r.get("content").forEach(x -> out.add(x.get("id").asText()));
            if (r.get("content").size() < 100) break;
        }
        return out;
    }

    private String kimchiId() {
        return jdbc.queryForObject("SELECT menu_id::text FROM recipe WHERE menu_name LIKE '%ข้าวผัดกิมจิ%' LIMIT 1", String.class);
    }

    /** เมนูที่ tag (หลังชั้นทับ) มี tag อาหารต่างชาติ */
    private Set<String> foreignIds() {
        return new HashSet<>(jdbc.queryForList("""
                SELECT r.menu_id::text FROM recipe r LEFT JOIN recipe_override o ON o.menu_id = r.menu_id
                WHERE coalesce(o.tags, r.tags) ?| array['อาหารเกาหลี','อาหารญี่ปุ่น','อาหารฝรั่ง','อาหารเม็กซิกัน']""", String.class));
    }

    @Test
    void thaiTabExcludesForeignCuisineTags() throws Exception {
        Set<String> all = ids("tags=เมนูผัด");
        Set<String> thai = ids("tags=เมนูผัด&excludeTags=" + THAI_TAB_EXCLUDE);
        assertThat(all).contains(kimchiId());
        assertThat(thai).isNotEmpty().doesNotContain(kimchiId()).doesNotContainAnyElementsOf(foreignIds());
        assertThat(all).containsAll(thai);
        // ทาโก้ยังไม่มี tag สัญชาติในข้อมูลต้นทาง → ติดผ่านชั้นทับแล้วแท็บไทยตัดออก
        // (DB ที่รัน database/fixes/2026-10-24_home_tab_tags.sql แล้ว มีชั้นทับนี้อยู่ก่อน → ตรวจผลอย่างเดียว)
        if (hasOverride(TACO)) {
            assertThat(thai).doesNotContain(TACO);
            assertThat(all).contains(TACO);
            return;
        }
        assertThat(thai).contains(TACO);
        overrideTags(TACO, sourceTagsWith(TACO, "อาหารเม็กซิกัน"));
        assertThat(ids("tags=เมนูผัด&excludeTags=" + THAI_TAB_EXCLUDE)).doesNotContain(TACO);
        assertThat(ids("tags=เมนูผัด")).contains(TACO);   // ยังเป็นเมนูผัด
    }

    @Test
    void removedTagMenuStillSearchable() throws Exception {
        if (!hasOverride(OXTAIL_SOUP)) {   // DB ที่รันไฟล์แก้ tag แล้ว → ชั้นทับมีอยู่แล้ว ตรวจผลด้านล่างอย่างเดียว
            assertThat(ids("tags=อาหารตามสั่ง")).contains(OXTAIL_SOUP);
            overrideTags(OXTAIL_SOUP, sourceTagsWithout(OXTAIL_SOUP, "อาหารตามสั่ง"));
        }
        assertThat(ids("tags=อาหารตามสั่ง")).doesNotContain(OXTAIL_SOUP);
        assertThat(ids("search=ซุปหางวัว")).contains(OXTAIL_SOUP);
        JsonNode found = json.readTree(mvc.perform(get("/api/recipes/search?q=ซุปหางวัว")).andReturn().getResponse().getContentAsString());
        List<String> foundIds = new ArrayList<>();
        found.forEach(x -> foundIds.add(x.get("id").asText()));
        assertThat(foundIds).contains(OXTAIL_SOUP);
    }

    @Test
    void aiChatStirFryPoolStillHasKimchiFriedRice() {
        Conditions c = new ConditionParser(props, index.vocabulary()).parse("ขอเมนูผัด", List.of());
        List<UUID> pool = new PoolBuilder(props).build(index.menus().values(), c, List.of(), m -> 0).ids();
        assertThat(pool).contains(UUID.fromString(kimchiId()));
    }
}
