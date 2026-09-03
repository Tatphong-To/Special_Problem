package com.food.backend.api.browse.dto;

import com.food.backend.domain.ingredient.IngredientMaster;

import java.util.UUID;

/** ingredient แบบย่อ (list). category = bucket code (MEAT/PRODUCE/... หรือ null). */
public record IngredientSummary(UUID id, String name, String category) {
    public static IngredientSummary of(IngredientMaster im) {
        return new IngredientSummary(im.getId(), im.getName(), im.getCategory());
    }
}
