package com.food.backend.service.like;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.api.browse.dto.RecipeSummary;
import com.food.backend.api.common.PageRequests;
import com.food.backend.api.common.PageResponse;
import com.food.backend.exception.ForbiddenException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.SpinHistoryRepository;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.service.preference.FoodPreferenceService;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * ถูกใจ / ยกเลิกถูกใจเมนู (เฉพาะผู้ใช้ที่ login) — ใช้คำนวณโปรไฟล์ความชอบ (PreferenceProfileService อ่าน like สดทุกครั้ง
 * จึงไม่ต้องแก้ users.food_preferences). เก็บบริบทไว้ให้หน้าประวัติ: spin_history_id, preference_snapshot, source.
 */
@Service
public class RecipeLikeService {

    public static final Set<String> SOURCES = Set.of("RANDOM", "AI", "DETAIL");

    /**
     * @param displayName ชื่อสั้นสำหรับการ์ด (logic เดียวกับการ์ดผลสุ่ม) — ต่อท้ายภายหลัง ไม่กระทบ client เดิม
     * @param calories    ยังไม่มีโภชนาการรายเมนู → null (frontend ซ่อน)
     */
    public record LikedRecipe(RecipeSummary recipe, OffsetDateTime likedAt, String displayName, String calories) {
    }

    private final UserRecipeLikeRepository likes;
    private final RecipeRepository recipes;
    private final SpinHistoryRepository history;
    private final FoodPreferenceService foodPreferences;
    private final ObjectMapper json;
    private final Clock clock;
    private final RecipePresentation presentation;

    public RecipeLikeService(UserRecipeLikeRepository likes, RecipeRepository recipes, SpinHistoryRepository history,
                             FoodPreferenceService foodPreferences, ObjectMapper json, Clock clock,
                             RecipePresentation presentation) {
        this.likes = likes;
        this.recipes = recipes;
        this.history = history;
        this.foodPreferences = foodPreferences;
        this.json = json;
        this.clock = clock;
        this.presentation = presentation;
    }

    /**
     * idempotent — กดซ้ำไม่ error ไม่สร้างแถวซ้ำ (บริบทของครั้งแรกคงไว้).
     *
     * @param spinId ผลการสุ่มที่ถูกใจ (null ได้) — ต้องเป็นของผู้ใช้คนนี้และเป็นเมนูเดียวกัน ไม่งั้น 403
     * @param source ที่มา (null ได้) — ต้องอยู่ใน {@link #SOURCES}
     */
    @Transactional
    public void like(UUID userId, UUID recipeId, UUID spinId, String source) {
        requireRecipe(recipeId);
        if (spinId != null) {
            var spin = history.findById(spinId)
                    .orElseThrow(() -> new ForbiddenException("ไม่สามารถอ้างอิงผลการสุ่มนี้ได้"));
            if (!userId.equals(spin.userId()) || !recipeId.equals(spin.recipeId())) {
                throw new ForbiddenException("ไม่สามารถอ้างอิงผลการสุ่มนี้ได้");
            }
        }
        likes.likeIfAbsent(userId, recipeId, OffsetDateTime.now(clock), spinId,
                snapshot(foodPreferences.get(userId)), source);
    }

    /** หน้ารายละเอียดเมนู: ผู้ใช้คนนี้ถูกใจเมนูนี้อยู่หรือไม่ */
    @Transactional(readOnly = true)
    public boolean isLiked(UUID userId, UUID recipeId) {
        requireRecipe(recipeId);
        return likes.existsLike(userId, recipeId);
    }

    /** idempotent — ยังไม่เคยถูกใจก็ไม่ error */
    @Transactional
    public void unlike(UUID userId, UUID recipeId) {
        requireRecipe(recipeId);
        likes.unlike(userId, recipeId);
    }

    /** เรียงจากถูกใจล่าสุด */
    @Transactional(readOnly = true)
    public PageResponse<LikedRecipe> liked(UUID userId, Integer page, Integer size) {
        var pageable = PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.of(likes.findPageByUser(userId, pageable),
                l -> new LikedRecipe(RecipeSummary.of(l.getRecipe()), l.getCreatedAt(),
                        presentation.shortName(l.getRecipe().getMenuId(), l.getRecipe().getMenuName()), null));
    }

    private String snapshot(List<String> prefs) {
        if (prefs == null) return null;
        try {
            return json.writeValueAsString(prefs);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void requireRecipe(UUID recipeId) {
        if (!recipes.existsById(recipeId)) {
            throw new NotFoundException("recipe");
        }
    }
}
