package com.food.backend.api.browse.dto;

import java.util.List;
import java.util.UUID;

/** ingredient เต็ม (`GET /api/ingredients/{id}`) + สินค้าที่ match ได้ (product.ingredient_id). */
public record IngredientDetail(
        UUID id,
        String name,
        String category,
        List<ProductDto> products
) {
}
