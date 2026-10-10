package com.food.backend.service.browse;

import com.food.backend.api.browse.dto.RecipeDetail;
import com.food.backend.api.browse.dto.RecipeSummary;
import com.food.backend.api.common.PageResponse;
import com.food.backend.domain.recipe.Recipe;
import com.food.backend.domain.recipe.RecipeIngredient;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.ProductRepository;
import com.food.backend.repository.RecipeIngredientRepository;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.RecipeStepRepository;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class RecipeQueryService {

    private final RecipeRepository recipes;
    private final RecipeIngredientRepository recipeIngredients;
    private final RecipeStepRepository recipeSteps;
    private final ProductRepository products;
    private final RecipePresentation presentation;

    public RecipeQueryService(RecipeRepository recipes,
                              RecipeIngredientRepository recipeIngredients,
                              RecipeStepRepository recipeSteps,
                              ProductRepository products,
                              RecipePresentation presentation) {
        this.recipes = recipes;
        this.recipeIngredients = recipeIngredients;
        this.recipeSteps = recipeSteps;
        this.products = products;
        this.presentation = presentation;
    }

    public PageResponse<RecipeSummary> browse(String search, String tagsCsv, boolean tagsAny, Pageable pageable) {
        List<String> tags = parseTags(tagsCsv);
        String tagsJson = tags.isEmpty() ? null : toJsonArray(tags);
        String tagsArr = tags.isEmpty() ? null : toPgArray(tags);
        return PageResponse.of(
                recipes.browse(blankToNull(search), tagsJson, tagsArr, tagsAny, pageable),
                r -> RecipeSummary.of(r, presentation.shortName(r.getMenuName()))
        );
    }

    public RecipeDetail detail(UUID id) {
        Recipe r = recipes.findById(id).orElseThrow(() -> new NotFoundException("recipe " + id));

        List<RecipeIngredient> rows = recipeIngredients.findByRecipeMenuIdOrderByPosition(id);
        Map<UUID, ProductRepository.IngredientMedia> media = new HashMap<>();
        Map<UUID, List<ProductRepository.IngredientOffer>> offers = new HashMap<>();
        Set<UUID> ingredientIds = new HashSet<>();
        rows.forEach(ri -> ingredientIds.add(ri.getIngredient().getId()));
        if (!ingredientIds.isEmpty()) {
            products.findMediaForIngredients(ingredientIds).forEach(m -> media.put(m.getIngredientId(), m));
            products.findOffersForIngredients(ingredientIds)
                    .forEach(o -> offers.computeIfAbsent(o.getIngredientId(), k -> new ArrayList<>()).add(o));
        }
        List<RecipeDetail.Ingredient> ings = rows.stream()
                .map(ri -> toIngredient(ri, media.get(ri.getIngredient().getId()),
                        offers.getOrDefault(ri.getIngredient().getId(), List.of()))).toList();
        List<RecipeDetail.Step> steps = recipeSteps.findByRecipeMenuIdOrderByStepNumber(id).stream()
                .map(st -> new RecipeDetail.Step(st.getStepNumber(), st.getInstruction(), null,
                        presentation.stepText(st.getInstruction())))
                .filter(st -> st.text() != null)
                .toList();

        return new RecipeDetail(
                r.getMenuId(), r.getMenuName(), r.getTags(), r.getImageUrl(), r.getServings(),
                r.getPrepTimeMinutes(), r.getCookTimeMinutes(), r.getSource(), r.getSourceUrl(),
                presentation.description(r.getDescription()), ings, steps,
                presentation.shortName(r.getMenuName()), null, presentation.highlights(r.getTags(), false), null
        );
    }

    private RecipeDetail.Ingredient toIngredient(RecipeIngredient ri, ProductRepository.IngredientMedia m,
                                                 List<ProductRepository.IngredientOffer> offers) {
        return new RecipeDetail.Ingredient(
                ri.getIngredient().getId(), ri.getIngredient().getName(),
                ri.getQuantity(), ri.getUnit(), blankToNull(ri.getQuantityText()), ri.getPosition(),
                m == null ? null : RecipePresentation.safeHttpUrl(m.getImageUrl()),
                m == null ? null : RecipePresentation.safeHttpUrl(m.getSourceUrl()),
                ProductOffers.of(offers)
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
