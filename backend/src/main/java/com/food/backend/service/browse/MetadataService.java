package com.food.backend.service.browse;

import com.food.backend.api.browse.CategoryBucket;
import com.food.backend.api.browse.dto.CategoryDto;
import com.food.backend.repository.IngredientMasterRepository;
import com.food.backend.repository.ProductRepository;
import com.food.backend.repository.RecipeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class MetadataService {

    private final RecipeRepository recipes;
    private final IngredientMasterRepository ingredients;
    private final ProductRepository products;

    public MetadataService(RecipeRepository recipes, IngredientMasterRepository ingredients,
                           ProductRepository products) {
        this.recipes = recipes;
        this.ingredients = ingredients;
        this.products = products;
    }

    /** tag ทั้งหมดที่มีในระบบ (distinct จาก recipe.tags jsonb array). */
    public List<String> tags() {
        return recipes.findDistinctTags();
    }

    /** 6 หมวด — serve ทั้ง browse filter และ category-fallback link. */
    public List<CategoryDto> categories() {
        Map<String, Long> ingCounts = new HashMap<>();
        for (Object[] row : ingredients.countByCategory()) {
            ingCounts.put((String) row[0], ((Number) row[1]).longValue());
        }

        Map<CategoryBucket, Long> prodCounts = new EnumMap<>(CategoryBucket.class);
        for (Object[] row : products.countByCategory()) {
            CategoryBucket b = CategoryBucket.PRODUCT_CATEGORY.get((String) row[0]);
            if (b != null) {
                prodCounts.merge(b, ((Number) row[1]).longValue(), Long::sum);
            }
        }

        return Arrays.stream(CategoryBucket.values())
                .map(b -> new CategoryDto(
                        b.code(), b.slug(), b.labelTh(),
                        ingCounts.getOrDefault(b.code(), 0L),
                        prodCounts.getOrDefault(b, 0L)))
                .toList();
    }
}
