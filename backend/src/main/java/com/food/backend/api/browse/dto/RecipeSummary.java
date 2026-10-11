package com.food.backend.api.browse.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.domain.recipe.Recipe;
import com.food.backend.service.recipe.RecipeImage;

import java.util.UUID;

/**
 * recipe แบบย่อ (list). ไม่มี description / ingredients / steps.
 * ฟิลด์แสดงผลเพิ่มต่อท้ายแบบไม่ทำ client เดิมพัง:
 *
 * @param imageUrl    รูปของเราบน Cloudinary ขนาดการ์ด (RecipeImage.card) — ยังไม่มีรูป → null
 * @param displayName ชื่อสั้นแบบการ์ดหน้าอื่น (RecipePresentation.shortName) — ไม่ได้คำนวณ → null
 * @param calories    ยังไม่มีโภชนาการรายเมนู → null (หน้าเว็บต้องซ่อน ไม่แสดง 0)
 */
public record RecipeSummary(
        UUID id,
        String menuName,
        JsonNode tags,
        String imageUrl,
        Integer servings,
        Integer prepTimeMinutes,
        Integer cookTimeMinutes,
        String source,
        String displayName,
        String calories
) {
    public static RecipeSummary of(Recipe r) {
        return of(r, null);
    }

    public static RecipeSummary of(Recipe r, String displayName) {
        return new RecipeSummary(r.getMenuId(), r.getMenuName(), r.getTags(), RecipeImage.card(r.getCdnImageUrl()),
                r.getServings(), r.getPrepTimeMinutes(), r.getCookTimeMinutes(), r.getSource(), displayName, null);
    }
}
