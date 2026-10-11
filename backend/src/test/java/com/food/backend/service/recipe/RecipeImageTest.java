package com.food.backend.service.recipe;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeImageTest {

    private static final String CDN =
            "https://res.cloudinary.com/demo/image/upload/v1760000000/kinrai/recipes/recipe_1d4b56dd-3706-4d01-8e1e-db97861fe4db.webp";

    @Test
    void noOwnImageGivesNull() {
        assertThat(RecipeImage.card(null)).isNull();
        assertThat(RecipeImage.detail("  ")).isNull();
        assertThat(RecipeImage.card("javascript:alert(1)")).isNull();
    }

    @Test
    void insertsSizeAndAutoFormatAfterUpload() {
        assertThat(RecipeImage.card(CDN)).isEqualTo(
                "https://res.cloudinary.com/demo/image/upload/c_limit,w_600,f_auto,q_auto/v1760000000/kinrai/recipes/"
                        + "recipe_1d4b56dd-3706-4d01-8e1e-db97861fe4db.webp");
        assertThat(RecipeImage.detail(CDN)).contains("/image/upload/c_limit,w_1200,f_auto,q_auto/v1760000000/");
    }

    @Test
    void nonCloudinaryHttpsUrlIsPassedThroughUnchanged() {
        assertThat(RecipeImage.card("https://example.com/a.webp")).isEqualTo("https://example.com/a.webp");
    }
}
