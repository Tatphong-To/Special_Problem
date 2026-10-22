package com.food.backend.service.recipe;

import com.food.backend.config.NonMealProperties;
import com.food.backend.config.RecipeQualityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** ตัวกรองของการแนะนำ = suspect + เมนูที่ไม่ใช่มื้ออาหาร (app.non-meal.*) */
class RecommendableRecipesTest {

    private static final UUID SUSPECT = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID DESSERT = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID MEAL = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static ByteArrayResource file(String text) {
        return new ByteArrayResource(text.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public boolean exists() {
                return true;
            }
        };
    }

    private static RecommendableRecipes of(boolean exclude) {
        SuspectRecipes suspects = new SuspectRecipes(new RecipeQualityProperties(true, file(SUSPECT + "  # ซ้ำ\n")));
        return new RecommendableRecipes(suspects, new NonMealProperties(exclude,
                file("# ของหวาน\n" + DESSERT + "  # ของหวาน — ขนมชั้น\nnot-a-uuid\n"), List.of("sweet")));
    }

    @Test
    void onHidesSuspectsAndNonMealAndSweetPreference() {
        RecommendableRecipes r = of(true);
        assertThat(r.isHidden(SUSPECT)).isTrue();
        assertThat(r.isHidden(DESSERT)).isTrue();
        assertThat(r.isHidden(MEAL)).isFalse();
        assertThat(r.isNonMeal(DESSERT)).isTrue();
        assertThat(r.isNonMeal(SUSPECT)).isFalse();
        assertThat(r.hiddenIds()).containsExactlyInAnyOrder(SUSPECT, DESSERT);
        assertThat(r.nonMealExcluded()).isTrue();
        assertThat(r.hiddenPreferences()).containsExactly("sweet");
        // ค้นหาเพิ่มมื้อใช้กติกาเดียวกัน
        assertThat(r.hiddenFromSearch(DESSERT)).isTrue();
        assertThat(r.hiddenFromSearch(MEAL)).isFalse();
    }

    /** หน้าตั้งค่าแอดมินเอา "ของหวาน" ออกจากประเภทที่ซ่อน → ของหวานแนะนำได้ และตัวเลือก "รสหวาน" กลับมา */
    @Test
    void dessertNotHiddenBringsSweetOptionBack() {
        RecommendableRecipes r = of(true);
        r.usePolicy(new RecommendableRecipes.NonMealPolicy() {
            public boolean excluded() { return true; }
            public java.util.Set<String> hiddenCategories() { return java.util.Set.of("เครื่องดื่ม", "ค็อกเทล"); }
            public List<String> hiddenPreferences() { return List.of("sweet"); }
        });
        assertThat(r.isHidden(DESSERT)).isFalse();
        assertThat(r.hiddenFromSearch(DESSERT)).isFalse();
        assertThat(r.hiddenPreferences()).isEmpty();
    }

    @Test
    void offKeepsOnlySuspects() {
        RecommendableRecipes r = of(false);
        assertThat(r.isHidden(DESSERT)).isFalse();
        assertThat(r.isHidden(SUSPECT)).isTrue();
        assertThat(r.nonMealExcluded()).isFalse();
        assertThat(r.hiddenPreferences()).isEmpty();
        assertThat(r.hiddenFromSearch(DESSERT)).isFalse();
    }

    @Test
    void generatedListLoadsFromClasspath() {
        RecommendableRecipes r = new RecommendableRecipes(new SuspectRecipes(new RecipeQualityProperties(false, null)),
                new NonMealProperties(true, new ClassPathResource("recipe-quality/non-meal-recipes.txt"), List.of()));
        assertThat(r.hiddenIds()).hasSizeGreaterThan(100);
    }
}
