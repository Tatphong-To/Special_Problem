package com.food.backend.api.browse.dto;

/**
 * 1 หมวดวัตถุดิบ — serve ทั้ง browse filter (5.6) และ category-fallback link (5.5).
 * code = param `?category=`; slug = URL `/category/{slug}` + ingredient_resolution.fallback_category_slug.
 */
public record CategoryDto(
        String code,
        String slug,
        String labelTh,
        long ingredientCount,
        long productCount
) {
}
