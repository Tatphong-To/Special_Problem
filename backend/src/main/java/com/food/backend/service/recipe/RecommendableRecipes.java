package com.food.backend.service.recipe;

import com.food.backend.config.NonMealProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * ตัวกรองชุดเดียวของ "การแนะนำ" ทุกจุด (สุ่ม แบนเนอร์ แชต AI เมนูแนะนำในผลวิเคราะห์/Dashboard การ์ดหน้าแรก):
 * ซ่อน = แอดมินซ่อน (recipe_override HIDDEN) หรือ (ไม่ได้ถูกแอดมินเปิด SHOWN และ (อยู่ใน suspect-recipes หรือเป็นเมนูที่ไม่ใช่มื้ออาหาร
 * ในประเภทที่ซ่อนอยู่ตาม {@link NonMealPolicy})).
 * ค้นหาเพิ่มมื้อใช้ {@link #hiddenFromSearch} — กติกาเดียวกัน (เมนูที่ไม่ใช่มื้ออาหารในประเภทที่ซ่อนค้นไม่เจอ — เจ้าของตัดสิน 2026-10-22).
 * ตัวเลือก "รสหวาน" ซ่อนเมื่อประเภท {@value #DESSERT} ถูกซ่อนเท่านั้น ({@link #hiddenPreferences}).
 */
@Component
public class RecommendableRecipes {

    /** สวิตช์การซ่อนเมนูที่ไม่ใช่มื้ออาหาร (ค่าจาก application.yml หรือหน้าตั้งค่าแอดมิน) */
    public interface NonMealPolicy {
        boolean excluded();

        /** ประเภทที่ซ่อน (ของหวาน / เครื่องดื่ม / ค็อกเทล / ขนมขบเคี้ยว ...) */
        Set<String> hiddenCategories();

        List<String> hiddenPreferences();
    }

    /** แหล่งที่ทำให้เมนูถูกซ่อน (แสดงในหน้าแอดมิน) */
    public record HiddenSource(String key, String label) {
    }

    /** ประเภทของหวานในไฟล์ non-meal-recipes.txt (scraper non_meal_recipes.LABELS["dessert"]) */
    public static final String DESSERT = "ของหวาน";

    private static final Logger log = LoggerFactory.getLogger(RecommendableRecipes.class);

    private final SuspectRecipes suspects;
    private final Map<UUID, String> nonMealCategory;
    private final RecipeOverrides overrides;
    private NonMealPolicy policy;
    private volatile Set<UUID> hidden;

    /** ใช้ในเทสต์ (ไม่มีชั้นทับ, สวิตช์จาก properties) */
    public RecommendableRecipes(SuspectRecipes suspects, NonMealProperties props) {
        this(suspects, props, null);
    }

    @Autowired
    public RecommendableRecipes(SuspectRecipes suspects, NonMealProperties props, RecipeOverrides overrides) {
        this.suspects = suspects;
        this.overrides = overrides;
        this.nonMealCategory = RecipeIdList.readCategories(props.idsFile(), "non-meal");
        Set<String> all = Set.copyOf(nonMealCategory.values());
        this.policy = new NonMealPolicy() {
            public boolean excluded() { return props.exclude(); }
            public Set<String> hiddenCategories() { return all; }
            public List<String> hiddenPreferences() { return props.hiddenPreferences(); }
        };
        log.info("non-meal: exclude={} ({} recipes in {} categories, hidden preferences {})",
                props.exclude(), nonMealCategory.size(), new TreeSet<>(all), props.hiddenPreferences());
    }

    /** หน้าตั้งค่าแอดมิน (app_setting) แทนค่าจาก application.yml */
    public void usePolicy(NonMealPolicy policy) {
        this.policy = policy;
        invalidate();
    }

    @EventListener(RecipeOverrides.Changed.class)
    public void invalidate() {
        hidden = null;
    }

    /** true = ไม่แนะนำ */
    public boolean isHidden(UUID recipeId) {
        if (overrides != null) {
            if (overrides.hiddenByAdmin(recipeId)) return true;
            if (overrides.shownByAdmin(recipeId)) return false;
        }
        return suspects.isExcluded(recipeId) || nonMealHidden(recipeId);
    }

    /** ทุก id ที่ไม่แนะนำ (ใช้ใน SQL) */
    public Set<UUID> hiddenIds() {
        Set<UUID> h = hidden;
        if (h == null) {
            Set<UUID> all = new HashSet<>(suspects.ids());
            nonMealCategory.forEach((id, cat) -> { if (nonMealHidden(id)) all.add(id); });
            if (overrides != null) {
                all.removeAll(overrides.shownIds());
                all.addAll(overrides.hiddenIds());
            }
            h = Set.copyOf(all);
            hidden = h;
        }
        return h;
    }

    /** ถูกซ่อนจากไฟล์ตอนนี้ (suspect / ไม่ใช่มื้ออาหารในประเภทที่ซ่อน) — ไม่สนชั้นทับของแอดมิน */
    public boolean hiddenByFiles(UUID recipeId) {
        return suspects.isExcluded(recipeId) || nonMealHidden(recipeId);
    }

    /** ค้นหาเพิ่มมื้อ: กติกาเดียวกับการแนะนำ (suspect / ไม่ใช่มื้ออาหารในประเภทที่ซ่อน / แอดมินซ่อน, แอดมินเปิดทับได้) */
    public boolean hiddenFromSearch(UUID recipeId) {
        return isHidden(recipeId);
    }

    /** ทุกแหล่งที่ซ่อนเมนูนี้ (รวมที่ถูกแอดมินเปิดทับ — หน้าแอดมินแสดงคู่กับสถานะจริง) */
    public List<HiddenSource> hiddenSources(UUID recipeId) {
        List<HiddenSource> out = new ArrayList<>();
        if (overrides != null && overrides.hiddenByAdmin(recipeId)) out.add(new HiddenSource("admin", "ซ่อนโดยแอดมิน"));
        if (suspects.isExcluded(recipeId)) out.add(new HiddenSource("suspect", "ข้อมูลไม่ตรง (suspect-recipes.txt)"));
        String cat = nonMealCategory.get(recipeId);
        if (cat != null && nonMealHidden(recipeId)) out.add(new HiddenSource("non-meal", "ไม่ใช่มื้ออาหาร: " + cat));
        return out;
    }

    /** true = เปิดการซ่อนเมนูที่ไม่ใช่มื้ออาหาร */
    public boolean nonMealExcluded() {
        return policy.excluded();
    }

    /** อยู่ในรายการเมนูที่ไม่ใช่มื้ออาหาร (ไม่สนสวิตช์) */
    public boolean isNonMeal(UUID recipeId) {
        return nonMealCategory.containsKey(recipeId);
    }

    /** ประเภทของเมนูที่ไม่ใช่มื้ออาหาร — ไม่อยู่ในรายการ → null */
    public String nonMealCategory(UUID recipeId) {
        return nonMealCategory.get(recipeId);
    }

    /** ทุกประเภทในไฟล์ non-meal-recipes.txt + จำนวนเมนู */
    public Map<String, Long> nonMealCategoryCounts() {
        Map<String, Long> out = new java.util.TreeMap<>();
        nonMealCategory.values().forEach(c -> out.merge(c, 1L, Long::sum));
        return out;
    }

    public Set<UUID> nonMealIds() {
        return nonMealCategory.keySet();
    }

    /**
     * key ของตัวเลือกความชอบที่ซ่อน/ไม่มีผล — ว่างเมื่อปิดสวิตช์ หรือเมื่อประเภท {@value #DESSERT} ไม่ได้ถูกซ่อน
     * (หน้าตั้งค่าแอดมินเอาของหวานออกจากประเภทที่ซ่อน → แนะนำของหวานได้ ตัวเลือก "รสหวาน" ต้องกลับมาด้วย)
     */
    public List<String> hiddenPreferences() {
        return policy.excluded() && policy.hiddenCategories().contains(DESSERT) ? policy.hiddenPreferences() : List.of();
    }

    public SuspectRecipes suspects() {
        return suspects;
    }

    private boolean nonMealHidden(UUID id) {
        String cat = nonMealCategory.get(id);
        return cat != null && policy.excluded() && policy.hiddenCategories().contains(cat);
    }
}
