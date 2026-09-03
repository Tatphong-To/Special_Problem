package com.food.backend.service.browse;

import com.food.backend.api.browse.dto.RecipeDetail;
import com.food.backend.api.browse.dto.RecipeSummary;
import com.food.backend.api.common.PageResponse;
import com.food.backend.domain.recipe.Recipe;
import com.food.backend.domain.recipe.RecipeIngredient;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.RecipeIngredientRepository;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.RecipeStepRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class RecipeQueryService {

    private final RecipeRepository recipes;
    private final RecipeIngredientRepository recipeIngredients;
    private final RecipeStepRepository recipeSteps;

    public RecipeQueryService(RecipeRepository recipes,
                              RecipeIngredientRepository recipeIngredients,
                              RecipeStepRepository recipeSteps) {
        this.recipes = recipes;
        this.recipeIngredients = recipeIngredients;
        this.recipeSteps = recipeSteps;
    }

    public PageResponse<RecipeSummary> browse(String search, String tagsCsv, boolean tagsAny, Pageable pageable) {
        List<String> tags = parseTags(tagsCsv);
        String tagsJson = tags.isEmpty() ? null : toJsonArray(tags);
        String tagsArr = tags.isEmpty() ? null : toPgArray(tags);
        return PageResponse.of(
                recipes.browse(blankToNull(search), tagsJson, tagsArr, tagsAny, pageable),
                RecipeSummary::of
        );
    }

    public RecipeDetail detail(UUID id) {
        Recipe r = recipes.findById(id).orElseThrow(() -> new NotFoundException("recipe " + id));

        List<RecipeDetail.Ingredient> ings = recipeIngredients.findByRecipeMenuIdOrderByPosition(id).stream()
                .map(this::toIngredient).toList();
        List<RecipeDetail.Step> steps = recipeSteps.findByRecipeMenuIdOrderByStepNumber(id).stream()
                .map(s -> new RecipeDetail.Step(s.getStepNumber(), s.getInstruction())).toList();

        return new RecipeDetail(
                r.getMenuId(), r.getMenuName(), r.getTags(), r.getImageUrl(), r.getServings(),
                r.getPrepTimeMinutes(), r.getCookTimeMinutes(), r.getSource(), r.getSourceUrl(),
                r.getDescription(), ings, steps
        );
    }

    private RecipeDetail.Ingredient toIngredient(RecipeIngredient ri) {
        return new RecipeDetail.Ingredient(
                ri.getIngredient().getId(), ri.getIngredient().getName(),
                ri.getQuantity(), ri.getUnit(), ri.getQuantityText(), ri.getPosition()
        );
    }

    // --- tag param helpers ---

    private static List<String> parseTags(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    /** ["a","b"] สำหรับ jsonb `@>` */
    private static String toJsonArray(List<String> tags) {
        return tags.stream()
                .map(t -> '"' + t.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
                .reduce((a, b) -> a + "," + b)
                .map(s -> "[" + s + "]")
                .orElse("[]");
    }

    /** {"a","b"} สำหรับ Postgres text[] cast */
    private static String toPgArray(List<String> tags) {
        return tags.stream()
                .map(t -> '"' + t.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
                .reduce((a, b) -> a + "," + b)
                .map(s -> "{" + s + "}")
                .orElse("{}");
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
