package com.food.backend.service.random;

import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.config.RandomSpinProperties;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.RecipeRepository.BannerCandidate;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * รูปแบนเนอร์ฝั่งซ้ายของหน้าโหมดสุ่ม: เมนูที่คะแนนโปรไฟล์สูงสุด {@code bannerSize} รูป;
 * ตรงความชอบน้อยกว่า {@code bannerMinSize} → เติมเมนูอื่นแบบสุ่มจนครบ {@code bannerSize}.
 */
@Service
public class RandomBannerService {

    public record BannerItem(UUID id, String name, String imageUrl) {
    }

    private final RecipeRepository recipes;
    private final PreferenceProfileService profiles;
    private final RandomSpinProperties props;
    private final RecommendableRecipes recommendable;
    private final com.food.backend.service.recipe.RecipeOverrides overrides;

    public RandomBannerService(RecipeRepository recipes, PreferenceProfileService profiles, RandomSpinProperties props,
                               RecommendableRecipes recommendable, com.food.backend.service.recipe.RecipeOverrides overrides) {
        this.recommendable = recommendable;
        this.overrides = overrides;
        this.recipes = recipes;
        this.profiles = profiles;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public List<BannerItem> banner(Map<String, Double> profile) {
        return banner(profile, Set.of());
    }

    /** blocked = เมนูที่มีอาหารที่ผู้ใช้แพ้ (ตัดเสมอ) */
    public List<BannerItem> banner(Map<String, Double> profile, Set<UUID> blocked) {
        List<BannerCandidate> all = overrides.apply(recipes.findBannerCandidates()).stream()
                .filter(c -> !recommendable.isHidden(c.id()))
                .filter(c -> !blocked.contains(c.id())).toList();
        List<BannerCandidate> picked = new ArrayList<>(
                profiles.rank(profile, all, BannerCandidate::tags).stream().limit(props.bannerSize()).toList());

        if (picked.size() < props.bannerMinSize()) {
            Set<UUID> used = new HashSet<>();
            picked.forEach(c -> used.add(c.id()));
            List<BannerCandidate> others = new ArrayList<>(all.stream().filter(c -> !used.contains(c.id())).toList());
            Collections.shuffle(others, ThreadLocalRandom.current());
            others.stream().limit(props.bannerSize() - picked.size()).forEach(picked::add);
        }
        return picked.stream().map(c -> new BannerItem(c.id(), c.name(), RecipeImage.detail(c.cdnImageUrl()))).toList();
    }
}
