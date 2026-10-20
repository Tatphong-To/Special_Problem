package com.food.backend.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AnalysisProperties;
import com.food.backend.domain.preference.FoodPreference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.PreparedStatement;
import java.util.*;

/**
 * ข้อมูลของเมนูที่ใช้วิเคราะห์ (อ่านจาก DB, ไม่มี state):
 * หมู่อาหาร = union ของ ingredient_food_group ของวัตถุดิบ, ทอด / ของหวาน จาก tag, แปรรูป จากชื่อวัตถุดิบ (คำใน config).
 * tag / รูปใช้ค่าที่แอดมินทับ (RecipeOverrides)
 */
@Component
public class MenuFacts {

    /**
     * @param imageUrl    recipe.image_url เดิม (ใช้คัดเมนูที่มีรูป เท่านั้น — ไม่ส่งให้หน้าเว็บ)
     * @param cdnImageUrl รูปของเราบน Cloudinary (ยังไม่ย่อ) — ส่งให้หน้าเว็บผ่าน RecipeImage
     */
    public record Facts(UUID id, String menuName, String imageUrl, JsonNode tags, List<String> groups,
                        boolean fried, boolean processed, boolean dessert, String cdnImageUrl) {
    }

    private final JdbcTemplate jdbc;
    private final AnalysisRules rules;
    private final ObjectMapper json;
    private final com.food.backend.service.recipe.RecipeOverrides overrides;

    public MenuFacts(JdbcTemplate jdbc, AnalysisRules rules, ObjectMapper json,
                     com.food.backend.service.recipe.RecipeOverrides overrides) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.json = json;
        this.overrides = overrides;
    }

    /** เมนูตาม id (ลำดับเดิม; id ที่ไม่มีใน DB ถูกตัด) */
    public Map<UUID, Facts> of(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return load("WHERE r.menu_id = ANY(?)", ids.toArray(UUID[]::new));
    }

    /** ทุกเมนูที่มีรูป (ผู้สมัครเมนูแนะนำ) */
    public Map<UUID, Facts> allWithImage() {
        return load("WHERE r.image_url IS NOT NULL AND r.image_url <> ''", null);
    }

    private Map<UUID, Facts> load(String where, UUID[] ids) {
        AnalysisProperties.Limit limit = rules.props().scoring().limit();
        Set<String> fried = new HashSet<>(limit.friedTags());
        Set<String> sweet = new HashSet<>(FoodPreference.SWEET.tags());

        Map<UUID, Set<String>> groups = new HashMap<>();
        query("""
                SELECT ri.menu_id, g.food_group FROM recipe r
                JOIN recipe_ingredient ri ON ri.menu_id = r.menu_id
                JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                """ + where + " GROUP BY ri.menu_id, g.food_group", ids, null,
                rs -> groups.computeIfAbsent(rs.getObject(1, UUID.class), k -> new HashSet<>()).add(rs.getString(2)));

        Set<UUID> processed = new HashSet<>();
        String[] patterns = limit.processedKeywords().stream().map(k -> "%" + k + "%").toArray(String[]::new);
        if (patterns.length > 0) {
            query("""
                    SELECT DISTINCT ri.menu_id FROM recipe r
                    JOIN recipe_ingredient ri ON ri.menu_id = r.menu_id
                    JOIN ingredient_master m ON m.id = ri.ingredient_id
                    """ + where + " AND m.name LIKE ANY(?)", ids, patterns,
                    rs -> processed.add(rs.getObject(1, UUID.class)));
        }

        Map<UUID, Facts> out = new LinkedHashMap<>();
        query("SELECT r.menu_id, r.menu_name, r.image_url, r.tags::text, r.cdn_image_url FROM recipe r " + where + " ORDER BY r.menu_id",
                ids, null, rs -> {
                    UUID id = rs.getObject(1, UUID.class);
                    JsonNode tags = overrides.tags(id, parse(rs.getString(4)));   // tag ที่แอดมินทับ
                    Set<String> tagSet = new HashSet<>();
                    if (tags != null && tags.isArray()) tags.forEach(t -> tagSet.add(t.asText()));
                    out.put(id, new Facts(id, rs.getString(2), rs.getString(3), tags,
                            rules.ordered(groups.getOrDefault(id, Set.of())),
                            tagSet.stream().anyMatch(fried::contains), processed.contains(id),
                            tagSet.stream().anyMatch(sweet::contains), overrides.cdnImageUrl(id, rs.getString(5))));
                });
        return out;
    }

    /** พารามิเตอร์ ? ตามลำดับ: ids (uuid[]) ถ้ามี แล้ว texts (text[]) ถ้ามี */
    private void query(String sql, UUID[] ids, String[] texts, RowCallbackHandler handler) {
        jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            int i = 1;
            if (ids != null) ps.setArray(i++, con.createArrayOf("uuid", ids));
            if (texts != null) ps.setArray(i, con.createArrayOf("text", texts));
            return ps;
        }, handler);
    }

    private JsonNode parse(String text) {
        if (text == null) return null;
        try {
            return json.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }
}
