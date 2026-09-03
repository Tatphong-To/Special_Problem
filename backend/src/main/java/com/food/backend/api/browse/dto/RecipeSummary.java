package com.food.backend.api.browse.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.domain.recipe.Recipe;

import java.util.UUID;

/** recipe แบบย่อ (list). ไม่มี description / ingredients / steps. */
public record RecipeSummary(
        UUID id,
        String menuName,
        JsonNode tags,
        String imageUrl,
        Integer servings,
        Integer prepTimeMinutes,
        Integer cookTimeMinutes,
        String source
) {
    public static RecipeSummary of(Recipe r) {
        return new RecipeSummary(r.getMenuId(), r.getMenuName(), r.getTags(), r.getImageUrl(),
                r.getServings(), r.getPrepTimeMinutes(), r.getCookTimeMinutes(), r.getSource());
    }
}
