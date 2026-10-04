package com.food.backend.domain.preference;

import com.food.backend.api.preference.FoodPreferenceController.FoodPreferencesRequest;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FoodPreferenceTest {

    @Test
    void allNineKeysExist() {
        assertThat(Arrays.stream(FoodPreference.values()).map(FoodPreference::key))
                .containsExactly("spicy", "sour", "sweet", "salty", "clean", "stir_fry", "fried", "soup_curry", "noodle");
    }

    @Test
    void mappingFollowsOwnerDecision() {
        assertThat(FoodPreference.SPICY.tags()).contains("รสเผ็ด", "เมนูผัดเผ็ด").doesNotContain("เมนูแกง");
        assertThat(FoodPreference.SOUR.tags()).contains("รสเปรี้ยว");
        assertThat(FoodPreference.SWEET.tags()).contains("รสหวาน", "เมนูของหวาน");
        assertThat(FoodPreference.SALTY.tags()).containsExactly("รสเค็ม");
        assertThat(FoodPreference.SOUP_CURRY.tags()).contains("เมนูแกง");
    }

    @Test
    void tagsForDedupesAndSkipsUnknown() {
        assertThat(FoodPreference.tagsFor(List.of("spicy", "sour", "bogus")))
                .containsOnlyOnce("เมนูยำ", "เมนูส้มตำ")
                .contains("รสเผ็ด", "รสเปรี้ยว");
    }

    @Test
    void problemRules() {
        assertThat(FoodPreference.problem(List.of("spicy", "noodle"))).isNull();
        assertThat(FoodPreference.problem(List.of())).contains("อย่างน้อย 1");
        assertThat(FoodPreference.problem(null)).contains("อย่างน้อย 1");
        assertThat(FoodPreference.problem(List.of("spicy", "SPICY"))).contains("ไม่ถูกต้อง");
        assertThat(FoodPreference.problem(List.of("spicy", "spicy"))).contains("ซ้ำ");
    }

    @Test
    void requestAnnotationUsesSameRules() {
        try (ValidatorFactory f = Validation.buildDefaultValidatorFactory()) {
            var v = f.getValidator();
            assertThat(v.validate(new FoodPreferencesRequest(List.of("clean")))).isEmpty();
            assertThat(v.validate(new FoodPreferencesRequest(List.of("x${1+1}"))))
                    .singleElement().satisfies(c -> assertThat(c.getMessage()).contains("x${1+1}"));
            assertThat(v.validate(new FoodPreferencesRequest(List.of("fried", "fried")))).hasSize(1);
        }
    }
}
