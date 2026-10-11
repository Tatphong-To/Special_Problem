package com.food.backend.service.recipe;

import com.food.backend.config.RecipeQualityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SuspectRecipesTest {

    private static final UUID A = UUID.fromString("30ce6ee5-2fa2-4754-96d7-fcf8be22f708");

    @Test
    void loadsIdsIgnoringCommentsAndJunk() {
        var file = new ByteArrayResource(("# header\n" + A + "  # ลาบเป็ด\n\nnot-a-uuid\n").getBytes(StandardCharsets.UTF_8));
        SuspectRecipes s = new SuspectRecipes(new RecipeQualityProperties(true, file));
        assertThat(s.ids()).containsExactly(A);
        assertThat(s.isExcluded(A)).isTrue();
        assertThat(s.isExcluded(UUID.randomUUID())).isFalse();
    }

    @Test
    void disabledExcludesNothing() {
        var file = new ByteArrayResource(A.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(new SuspectRecipes(new RecipeQualityProperties(false, file)).isExcluded(A)).isFalse();
    }

    @Test
    void shippedListHidesOnlyTheRecipeWithoutContent() {
        // 2026-10-03: ลาบเป็ด (A) แก้คำอธิบายแล้ว → ไม่ซ่อน; ซ่อน "5 สูตรพิซซ่า" (บทความรวมลิงก์ ไม่มีสูตรในหน้า)
        // + 2026-10-11 บทความซ้ำ 2 สูตร (กุ้งย่างเนย, กุ้งเต้น)
        SuspectRecipes s = new SuspectRecipes(new RecipeQualityProperties(true,
                new ClassPathResource("recipe-quality/suspect-recipes.txt")));
        assertThat(s.ids()).containsExactlyInAnyOrder(java.util.UUID.fromString("eb452e02-d25b-4fa7-b5e4-484488109854"),
                java.util.UUID.fromString("070ce2da-374c-4497-98d8-4576c562ecb1"),   // กุ้งย่างเนย ซ้ำ
                java.util.UUID.fromString("87d53b61-6a62-46d2-8a58-fd3067729e31"));  // กุ้งเต้น ซ้ำ
        assertThat(s.isExcluded(A)).isFalse();
    }
}
