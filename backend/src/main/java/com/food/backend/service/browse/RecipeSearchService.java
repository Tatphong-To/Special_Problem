package com.food.backend.service.browse;

import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.api.browse.dto.RecipeSearchItem;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.analysis.MenuFacts;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * ค้นหาเมนูตามชื่อ (ไม่แบ่งหน้า, ไม่เกิน {@link #LIMIT} รายการ): ตัดเมนูในรายการซ่อน (suspect-recipes) และเมนูที่มีอาหารที่ผู้ใช้แพ้.
 * เรียง: ชื่อสั้นขึ้นต้นด้วยคำค้น → ชื่อสั้นมีคำค้น → ตรงแค่คำโปรยในชื่อเต็ม แล้วตามความยาว/ชื่อ
 */
@Service
public class RecipeSearchService {

    public static final int LIMIT = 20;
    public static final int MIN_LENGTH = 2;
    private static final int MAX_LENGTH = 50;

    private record Row(UUID id, String menuName, String shortName, String cdnImageUrl) {
    }

    private final JdbcTemplate jdbc;
    private final RecommendableRecipes recommendable;
    private final AllergyService allergies;
    private final MenuFacts menus;
    private final RecipePresentation presentation;

    public RecipeSearchService(JdbcTemplate jdbc, RecommendableRecipes recommendable, AllergyService allergies, MenuFacts menus,
                               RecipePresentation presentation) {
        this.jdbc = jdbc;
        this.recommendable = recommendable;
        this.allergies = allergies;
        this.menus = menus;
        this.presentation = presentation;
    }

    /** คำค้นสั้นกว่า 2 ตัวอักษร → ว่าง; userId null (ไม่ login) → ไม่ตัดอาหารที่แพ้ */
    public List<RecipeSearchItem> search(String query, UUID userId) {
        String q = query == null ? "" : query.strip().replaceAll("\\s+", " ");
        if (q.codePointCount(0, q.length()) < MIN_LENGTH) return List.of();
        if (q.length() > MAX_LENGTH) q = q.substring(0, MAX_LENGTH);
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";

        Set<UUID> blocked = allergies.blockedMenus(userId);
        List<Row> rows = new ArrayList<>();
        // ชื่อบทความ หรือชื่อสั้นที่แอดมินตั้ง (recipe_override); ซ่อน = กติกาเดียวกับการแนะนำ (suspect / ไม่ใช่มื้ออาหาร / แอดมินซ่อน)
        jdbc.query("""
                SELECT r.menu_id, r.menu_name, coalesce(o.cdn_image_url, r.cdn_image_url) FROM recipe r
                LEFT JOIN recipe_override o ON o.menu_id = r.menu_id
                WHERE r.menu_name ILIKE ? OR o.short_name ILIKE ?""", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            if (recommendable.hiddenFromSearch(id) || blocked.contains(id)) return;
            String name = rs.getString(2);
            rows.add(new Row(id, name, presentation.shortName(id, name), rs.getString(3)));
        }, like, like);

        String needle = q.toLowerCase(Locale.ROOT);
        rows.sort(Comparator.comparingInt((Row r) -> rank(r.shortName(), needle))
                .thenComparingInt(r -> r.shortName().length())
                .thenComparing(Row::shortName).thenComparing(Row::id));
        List<Row> top = rows.subList(0, Math.min(LIMIT, rows.size()));
        Map<UUID, MenuFacts.Facts> facts = menus.of(top.stream().map(Row::id).toList());
        return top.stream().map(r -> {
            MenuFacts.Facts f = facts.get(r.id());
            return new RecipeSearchItem(r.id(), r.shortName(), r.menuName(), RecipeImage.card(r.cdnImageUrl()),
                    f == null ? List.of() : f.groups());
        }).toList();
    }

    private static int rank(String shortName, String needle) {
        String s = shortName.toLowerCase(Locale.ROOT);
        if (s.startsWith(needle)) return 0;
        return s.contains(needle) ? 1 : 2;
    }
}
