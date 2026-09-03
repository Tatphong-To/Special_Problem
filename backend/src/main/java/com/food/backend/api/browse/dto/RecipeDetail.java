package com.food.backend.api.browse.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** recipe เต็ม (`GET /api/recipes/{id}`) — summary + description + ingredients + steps. */
public record RecipeDetail(
        UUID id,
        String menuName,
        JsonNode tags,
        String imageUrl,
        Integer servings,
        Integer prepTimeMinutes,
        Integer cookTimeMinutes,
        String source,
        String sourceUrl,
        String description,
        List<Ingredient> ingredients,
        List<Step> steps
) {
    public record Ingredient(
            UUID ingredientId,
            String name,
            BigDecimal quantity,
            String unit,
            String quantityText,
            Integer position
    ) {
    }

    public record Step(Integer stepNumber, String instruction) {
    }
}
