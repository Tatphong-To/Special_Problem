package com.food.backend.service.airecommend;

import com.food.backend.service.recipe.RecipeImage;
import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.service.analysis.MenuFacts;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;

/**
 * ข้อมูลเมนูที่ใช้คัด (cache ในหน่วยความจำ 10 นาที — เมนูเปลี่ยนไม่บ่อย): เฉพาะเมนูที่มีรูปและไม่อยู่ในรายการซ่อน.
 * text = ชื่อเมนู + วัตถุดิบทั้งหมด + tag (ใช้หาคำ include และสิ่งที่แพ้ — รวมเครื่องปรุงด้วย เช่น แพ้ปลา → น้ำปลา)
 * foodText = ชื่อเมนู + วัตถุดิบที่เป็นอาหาร (มีหมู่อาหาร) + tag (ใช้กับ "ไม่กิน..." — "ไม่กินปลา" ไม่ตัดเมนูที่มีแค่น้ำปลา)
 */
@Component
public class MenuIndex {

    public record Menu(UUID id, String menuName, String shortName, String imageUrl, Set<String> tags,
                       List<String> groups, List<String> ingredients, String text, String foodText) {
    }

    private static final Duration TTL = Duration.ofMinutes(10);

    private final MenuFacts facts;
    private final JdbcTemplate jdbc;
    private final RecommendableRecipes recommendable;
    private final RecipePresentation presentation;
    private volatile Map<UUID, Menu> cache;
    private volatile long loadedAt;
    private volatile List<String> vocabulary;

    public MenuIndex(MenuFacts facts, JdbcTemplate jdbc, RecommendableRecipes recommendable, RecipePresentation presentation) {
        this.facts = facts;
        this.jdbc = jdbc;
        this.recommendable = recommendable;
        this.presentation = presentation;
    }

    /** แอดมินแก้ชั้นทับ (ซ่อน / ชื่อ / tag / รูป) → โหลดใหม่ครั้งถัดไป ไม่ต้องรอ 10 นาที */
    @org.springframework.context.event.EventListener(com.food.backend.service.recipe.RecipeOverrides.Changed.class)
    public void invalidate() {
        cache = null;
    }

    public Map<UUID, Menu> menus() {
        Map<UUID, Menu> c = cache;
        if (c == null || System.nanoTime() - loadedAt > TTL.toNanos()) {
            synchronized (this) {
                if (cache == null || System.nanoTime() - loadedAt > TTL.toNanos()) {
                    cache = load();
                    loadedAt = System.nanoTime();
                }
                c = cache;
            }
        }
        return c;
    }

    /** ชื่อวัตถุดิบที่ใช้ในหลายเมนู (>= 3) และยาว >= 3 ตัวอักษร — เป็นคำ include/exclude เพิ่มจาก config */
    public List<String> vocabulary() {
        if (vocabulary == null) {
            vocabulary = jdbc.queryForList("""
                    SELECT m.name FROM ingredient_master m JOIN recipe_ingredient ri ON ri.ingredient_id = m.id
                    WHERE length(m.name) >= 3 AND m.name !~ '[0-9 ]'
                    GROUP BY m.name HAVING count(DISTINCT ri.menu_id) >= 3""", String.class);
        }
        return vocabulary;
    }

    private Map<UUID, Menu> load() {
        Map<UUID, List<String>> ingredients = new HashMap<>();
        Map<UUID, List<String>> foodIngredients = new HashMap<>();
        jdbc.query("""
                SELECT ri.menu_id, m.name,
                       EXISTS (SELECT 1 FROM ingredient_food_group g WHERE g.ingredient_id = m.id) AS food
                FROM recipe_ingredient ri JOIN ingredient_master m ON m.id = ri.ingredient_id
                ORDER BY ri.menu_id, ri.position""",
                rs -> {
                    UUID id = rs.getObject(1, UUID.class);
                    ingredients.computeIfAbsent(id, k -> new ArrayList<>()).add(rs.getString(2));
                    if (rs.getBoolean(3)) foodIngredients.computeIfAbsent(id, k -> new ArrayList<>()).add(rs.getString(2));
                });
        Map<UUID, Menu> out = new LinkedHashMap<>();
        for (MenuFacts.Facts f : facts.allWithImage().values()) {
            if (recommendable.isHidden(f.id()) || RecipePresentation.safeHttpUrl(f.imageUrl()) == null) continue;
            Set<String> tags = new LinkedHashSet<>();
            JsonNode t = f.tags();
            if (t != null && t.isArray()) t.forEach(x -> tags.add(x.asText()));
            List<String> ings = ingredients.getOrDefault(f.id(), List.of());
            String text = (f.menuName() + " " + String.join(" ", ings) + " " + String.join(" ", tags)).toLowerCase(Locale.ROOT);
            String foodText = (f.menuName() + " " + String.join(" ", foodIngredients.getOrDefault(f.id(), List.of()))
                    + " " + String.join(" ", tags)).toLowerCase(Locale.ROOT);
            out.put(f.id(), new Menu(f.id(), f.menuName(), presentation.shortName(f.id(), f.menuName()),
                    RecipeImage.card(f.cdnImageUrl()), tags, f.groups(), ings, text, foodText));
        }
        return out;
    }
}
