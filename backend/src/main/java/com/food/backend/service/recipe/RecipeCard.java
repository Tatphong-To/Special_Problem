package com.food.backend.service.recipe;

import com.food.backend.service.recipe.RecipePresentation.Chip;

import java.util.List;
import java.util.UUID;

/**
 * เมนูสำหรับการ์ดผลสุ่ม. name = ชื่อสั้น, title = ชื่อบทความเต็ม (alt / aria).
 * calories = null จนกว่าจะมีโภชนาการรายเมนู (ingredient_food_mapping ยังว่าง) — frontend ซ่อนป้าย.
 */
public record RecipeCard(UUID id, String name, String title, String description, String imageUrl,
                         String calories, List<Chip> highlights) {
}
