package com.food.backend.service.recipe;

import com.food.backend.config.NonMealProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * ตัวกรองชุดเดียวของ "การแนะนำ" ทุกจุด (สุ่ม แบนเนอร์ แชต AI เมนูแนะนำในผลวิเคราะห์/Dashboard การ์ดหน้าแรก):
 * ซ่อนรายการ suspect-recipes + เมนูที่ไม่ใช่มื้ออาหาร (app.non-meal.*).
 * ค้นหาเพิ่มมื้อใช้ {@link SuspectRecipes} อย่างเดียว — ผู้ใช้ยังบันทึกของหวาน/เครื่องดื่มที่กินจริงได้.
 */
@Component
public class RecommendableRecipes {

    private static final Logger log = LoggerFactory.getLogger(RecommendableRecipes.class);

    private final SuspectRecipes suspects;
    private final Set<UUID> nonMeal;
    private final Set<UUID> hidden;
    private final List<String> hiddenPreferences;
    private final boolean nonMealExcluded;

    public RecommendableRecipes(SuspectRecipes suspects, NonMealProperties props) {
        this.suspects = suspects;
        this.nonMealExcluded = props.exclude();
        this.nonMeal = props.exclude() ? RecipeIdList.read(props.idsFile(), "non-meal") : Set.of();
        Set<UUID> all = new HashSet<>(suspects.ids());
        all.addAll(nonMeal);
        this.hidden = Set.copyOf(all);
        this.hiddenPreferences = props.exclude() ? props.hiddenPreferences() : List.of();
        log.info("non-meal: exclude={} ({} recipes hidden from recommendations, hidden preferences {})",
                props.exclude(), nonMeal.size(), hiddenPreferences);
    }

    /** true = ไม่แนะนำ (suspect หรือไม่ใช่มื้ออาหาร) */
    public boolean isHidden(UUID recipeId) {
        return hidden.contains(recipeId);
    }

    /** ทุก id ที่ไม่แนะนำ (ใช้ใน SQL) */
    public Set<UUID> hiddenIds() {
        return hidden;
    }

    /** true = เปิดการซ่อนเมนูที่ไม่ใช่มื้ออาหาร */
    public boolean nonMealExcluded() {
        return nonMealExcluded;
    }

    public boolean isNonMeal(UUID recipeId) {
        return nonMeal.contains(recipeId);
    }

    /** key ของตัวเลือกความชอบที่ซ่อน/ไม่มีผล (ว่างเมื่อปิด) */
    public List<String> hiddenPreferences() {
        return hiddenPreferences;
    }

    public SuspectRecipes suspects() {
        return suspects;
    }
}
