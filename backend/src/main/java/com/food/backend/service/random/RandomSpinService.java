package com.food.backend.service.random;

import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.config.RandomPickProperties;
import com.food.backend.config.RandomSpinProperties;
import com.food.backend.domain.recipe.Recipe;
import com.food.backend.exception.NoRecipeAvailableException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.SpinHistoryRepository;
import com.food.backend.repository.SpinHistoryRepository.Owner;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.service.preference.FoodPreferenceService;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.random.SpinQuotaService.GuestSubject;
import com.food.backend.service.random.SpinQuotaService.Quota;
import com.food.backend.service.random.SpinQuotaService.Subject;
import com.food.backend.service.random.SpinQuotaService.UserSubject;
import com.food.backend.service.recipe.RecipeCard;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * กดสุ่ม: ตัดโควตา → เลือกเมนู → บันทึก random_spin_history ใน transaction เดียว
 * (เลือกเมนูไม่สำเร็จ → exception → rollback → ไม่เสียโควตา). ผลล่าสุดของวันนี้ (เวลาไทย) ดึงซ้ำได้ (รีเฟรชไม่หาย).
 */
@Service
public class RandomSpinService {

    public record SpinOutcome(Quota quota, UUID spinId, RecipeCard recipe, boolean liked) {
    }

    public record Latest(UUID spinId, RecipeCard recipe, boolean liked, OffsetDateTime spunAt) {
    }

    private final SpinQuotaService quota;
    private final RandomMenuPicker picker;
    private final SpinHistoryRepository history;
    private final RecipeRepository recipes;
    private final UserRecipeLikeRepository likes;
    private final PreferenceProfileService profiles;
    private final FoodPreferenceService foodPreferences;
    private final AnonymousIdService anonIds;
    private final RecipePresentation presentation;
    private final RecommendableRecipes recommendable;
    private final com.food.backend.service.recipe.RecipeOverrides overrides;
    private final RandomPickProperties pickProps;
    private final RandomSpinProperties spinProps;
    private final Clock clock;
    private final com.food.backend.service.allergy.AllergyService allergies;

    public RandomSpinService(SpinQuotaService quota, RandomMenuPicker picker, SpinHistoryRepository history,
                             RecipeRepository recipes, UserRecipeLikeRepository likes,
                             PreferenceProfileService profiles, FoodPreferenceService foodPreferences,
                             AnonymousIdService anonIds, RecipePresentation presentation,
                             RecommendableRecipes recommendable,
                             RandomPickProperties pickProps, RandomSpinProperties spinProps, Clock clock,
            com.food.backend.service.allergy.AllergyService allergies,
            com.food.backend.service.recipe.RecipeOverrides overrides) {
        this.overrides = overrides;
        this.allergies = allergies;
        this.recommendable = recommendable;
        this.quota = quota;
        this.picker = picker;
        this.history = history;
        this.recipes = recipes;
        this.likes = likes;
        this.profiles = profiles;
        this.foodPreferences = foodPreferences;
        this.anonIds = anonIds;
        this.presentation = presentation;
        this.pickProps = pickProps;
        this.spinProps = spinProps;
        this.clock = clock;
    }

    /**
     * @param guestPreferences ความชอบที่ guest ส่งมากับ request (ตรวจแล้ว) — ใช้แค่ในหน่วยความจำ ไม่บันทึก
     */
    @Transactional
    public SpinOutcome spin(Subject subject, List<String> guestPreferences) {
        return spin(subject, guestPreferences, com.food.backend.service.allergy.Allergies.NONE);
    }

    /** @param guestAllergies อาหารที่แพ้ที่ guest ส่งมา (ตรวจแล้ว) — login ไม่ใช้ค่านี้ (ใช้ users.allergies เสมอ) */
    @Transactional
    public SpinOutcome spin(Subject subject, List<String> guestPreferences,
                            com.food.backend.service.allergy.Allergies guestAllergies) {
        Quota q = quota.consume(subject);

        Owner owner;
        Collection<String> popupKeys;
        Map<String, Double> profile;
        Set<UUID> blocked = Set.of();
        if (subject instanceof UserSubject u) {
            blocked = allergies.blockedMenus(u.userId());
            owner = Owner.user(u.userId());
            popupKeys = foodPreferences.get(u.userId());
            profile = profiles.profileFor(u.userId());
        } else {
            owner = Owner.guest(anonIds.hashKey(((GuestSubject) subject).anonId()));
            popupKeys = guestPreferences;
            profile = profiles.fromPopup(guestPreferences);
            blocked = allergies.blockedMenus(guestAllergies);
        }

        Set<UUID> allergyBlocked = blocked;   // อาหารที่แพ้ (login: DB, guest: ค่าที่ส่งมา) — ตัดเสมอ
        OffsetDateTime now = OffsetDateTime.now(clock);
        var recent = history.recentRecipeIds(owner, now.minusDays(pickProps.recentDays()));
        var candidates = overrides.apply(recipes.findBannerCandidates()).stream()
                .filter(c -> !recommendable.isHidden(c.id()))
                .filter(c -> !allergyBlocked.contains(c.id())).toList();
        var picked = picker.pick(candidates, profile, popupKeys, recent)
                .orElseThrow(NoRecipeAvailableException::new); // rollback → โควตาไม่ถูกตัด
        UUID spinId = history.insert(owner, picked.id(), now);
        return new SpinOutcome(q, spinId, card(picked.id()), isLiked(owner, picked.id()));
    }

    /** ผลการสุ่มล่าสุดของวันนี้ (เวลาไทย) ของบัญชี/guest คนนี้ */
    @Transactional(readOnly = true)
    public Optional<Latest> latest(Subject subject) {
        Owner owner = subject instanceof UserSubject u
                ? Owner.user(u.userId())
                : Owner.guest(anonIds.hashKey(((GuestSubject) subject).anonId()));
        LocalDate today = quota.today();
        OffsetDateTime from = today.atStartOfDay(spinProps.zone()).toOffsetDateTime();
        OffsetDateTime to = today.plusDays(1).atStartOfDay(spinProps.zone()).toOffsetDateTime();
        return history.latestBetween(owner, from, to)
                .map(e -> new Latest(e.id(), card(e.recipeId()), isLiked(owner, e.recipeId()), e.createdAt()));
    }

    public RecipeCard card(UUID recipeId) {
        Recipe r = recipes.findById(recipeId).orElseThrow(() -> new NotFoundException("recipe"));
        return new RecipeCard(r.getMenuId(), presentation.shortName(r.getMenuId(), r.getMenuName()), r.getMenuName(),
                presentation.description(r.getDescription()), RecipeImage.detail(r.getCdnImageUrl()), null,
                presentation.highlights(r.getTags(), false));
    }

    private boolean isLiked(Owner owner, UUID recipeId) {
        return owner.userId() != null && likes.existsLike(owner.userId(), recipeId);
    }
}
