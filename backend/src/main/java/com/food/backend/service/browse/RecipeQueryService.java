package com.food.backend.service.browse;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.service.recipe.RecipeImage;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@Transactional(readOnly = true)
public class RecipeQueryService {

    private final RecipeRepository recipes;
    private final RecipeIngredientRepository recipeIngredients;
    private final RecipeStepRepository recipeSteps;
    private final ProductRepository products;
    private final RecipePresentation presentation;
    private final com.food.backend.service.allergy.AllergyService allergies;
    private final com.food.backend.service.recipe.RecommendableRecipes recommendable;

    public RecipeQueryService(RecipeRepository recipes,
                              RecipeIngredientRepository recipeIngredients,
                              RecipeStepRepository recipeSteps,
                              ProductRepository products,
                              RecipePresentation presentation,
                              com.food.backend.service.allergy.AllergyService allergies,
                              com.food.backend.service.recipe.RecommendableRecipes recommendable) {
        this.allergies = allergies;
        this.recommendable = recommendable;
        this.recipes = recipes;
        this.recipeIngredients = recipeIngredients;
        this.recipeSteps = recipeSteps;
        this.products = products;
        this.presentation = presentation;
    }

    public PageResponse<RecipeSummary> browse(String search, String tagsCsv, boolean tagsAny, Pageable pageable) {
        return browse(search, tagsCsv, tagsAny, null, pageable);
    }

    /**
     * การ์ดหน้าแรก: ตัดเมนูที่ไม่แนะนำ (suspect + ไม่ใช่มื้ออาหาร) และ userId (login) → เมนูที่มีอาหารที่ผู้ใช้แพ้
     * ในระดับ query (จำนวนต่อหน้าไม่ลด)
     */
    public PageResponse<RecipeSummary> browse(String search, String tagsCsv, boolean tagsAny, UUID userId, Pageable pageable) {
        return browse(search, tagsCsv, tagsAny, null, userId, pageable);
    }

    /** excludeTagsCsv = ตัดเมนูที่มี tag ใด tag หนึ่ง (ว่าง = ไม่ตัด) */
    public PageResponse<RecipeSummary> browse(String search, String tagsCsv, boolean tagsAny, String excludeTagsCsv, UUID userId,
                                              Pageable pageable) {
        Set<UUID> blocked = new java.util.HashSet<>(allergies.blockedMenus(userId));
        blocked.addAll(recommendable.hiddenIds());
        String excluded = blocked.isEmpty() ? null
                : blocked.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",", "{", "}"));
        List<String> tags = parseTags(tagsCsv);
        String tagsJson = tags.isEmpty() ? null : toJsonArray(tags);
        String tagsArr = tags.isEmpty() ? null : toPgArray(tags);
        List<String> excludeTags = parseTags(excludeTagsCsv);
        String excludeTagsArr = excludeTags.isEmpty() ? null : toPgArray(excludeTags);
        return PageResponse.of(
                recipes.browse(blankToNull(search), tagsJson, tagsArr, tagsAny, excluded, excludeTagsArr, pageable),
                r -> RecipeSummary.of(r, presentation.shortName(r.getMenuId(), r.getMenuName()))
        );
    }

    public RecipeDetail detail(UUID id) {
        return detail(id, null);
    }

    /** userId (login) → allergyMatches = วัตถุดิบ/คำที่ตรงกับอาหารที่แพ้ (ไม่มี → null) */
    public RecipeDetail detail(UUID id, UUID userId) {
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
                r.getMenuId(), r.getMenuName(), r.getTags(), RecipeImage.detail(r.getCdnImageUrl()), r.getServings(),
                r.getPrepTimeMinutes(), r.getCookTimeMinutes(), r.getSource(), r.getSourceUrl(),
                presentation.description(r.getDescription()), ings, steps,
                presentation.shortName(r.getMenuId(), r.getMenuName()), null, presentation.highlights(r.getTags(), false), null,
                allergyMatches(userId, r.getMenuId(), r.getMenuName(), rows),
                r.getCdnImageUrl() == null ? null : credit(r.getImageCredit())
        );
    }

    private static final String DESIGNED_BY = "designed-by";
    /**
     * CC BY / CC BY-SA + เวอร์ชัน (+ รหัสประเทศของรุ่นพอร์ต 2.0–3.0 เช่น "CC BY-SA 3.0 th"; "Unported" = ไม่มีประเทศ)
     * → หน้าใบอนุญาตจริงบน creativecommons.org; ไม่มีเวอร์ชัน/รูปแบบอื่น → ไม่มีลิงก์ (check_images เตือนให้ระบุเวอร์ชัน)
     */
    private static final Pattern CC_BY = Pattern.compile(
            "(?i)^CC\\s+(BY(?:-SA)?)\\s+(1\\.0|2\\.0|2\\.5|3\\.0|4\\.0)(?:\\s+(unported|[a-z]{2,3}))?$");

    static String licenseUrl(String license) {
        if (license == null) return null;
        Matcher m = CC_BY.matcher(license.strip().replaceAll("\\s+", " "));
        if (!m.matches()) return null;
        String port = m.group(3) == null || m.group(3).equalsIgnoreCase("unported") ? "" : m.group(3).toLowerCase();
        if (!port.isEmpty() && m.group(2).equals("4.0")) return null;          // 4.0 ไม่มีรุ่นพอร์ต
        return "https://creativecommons.org/licenses/" + m.group(1).toLowerCase() + "/" + m.group(2) + "/"
                + (port.isEmpty() ? "" : port + "/");
    }

    /**
     * เครดิตจาก recipe.image_credit: รูป AI ({site, ai: true}) ต้องมีชื่อเครื่องมือ; รูปจากเว็บต้องมีลิงก์ http(s)
     * (ชื่อช่างภาพ / ใบอนุญาต มีก็แสดง — สคริปต์อัปโหลดตรวจความครบตามชนิดเว็บแล้ว) — ไม่ครบ → null
     */
    private static RecipeDetail.ImageCredit credit(JsonNode c) {
        if (c == null || !c.isObject()) return null;
        String site = c.path("site").asText("").strip();
        if (site.isEmpty()) return null;
        if (c.path("ai").asBoolean(false)) return new RecipeDetail.ImageCredit(site, null, null, true, null, null, null);
        String url = RecipePresentation.safeHttpUrl(c.path("url").asText(null));
        if (url == null) return null;
        String who = c.path("photographer").asText("").strip();
        String license = c.path("license").asText("").strip();
        if (DESIGNED_BY.equals(c.path("style").asText(""))) {
            // ข้อความเครดิตต้องมีชื่อผู้สร้าง ("designed by {ชื่อ} - {เว็บ}") — ไม่มีชื่อ = ข้อมูลไม่ครบ ไม่แสดง
            return who.isEmpty() ? null : new RecipeDetail.ImageCredit(site, who, url, false, null, DESIGNED_BY, null);
        }
        return new RecipeDetail.ImageCredit(site, who.isEmpty() ? null : who, url, false, license.isEmpty() ? null : license, null,
                licenseUrl(license));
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

    private List<String> allergyMatches(UUID userId, UUID menuId, String menuName, List<RecipeIngredient> rows) {
        if (userId == null) return null;
        List<String> m = allergies.matchesFor(userId, menuId, menuName, rows.stream().map(ri -> ri.getIngredient().getName()).toList());
        return m.isEmpty() ? null : m;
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
