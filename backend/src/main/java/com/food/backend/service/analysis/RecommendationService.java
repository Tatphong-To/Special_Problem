package com.food.backend.service.analysis;

import com.food.backend.service.analysis.MenuFacts.Facts;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * เมนูแนะนำหลังวิเคราะห์ — เลือกจาก DB ด้วยโค้ด (LLM ไม่ได้เลือก/ตั้งชื่อ):
 * มีรูป, ไม่อยู่ในรายการซ่อน, ไม่ซ้ำกับที่กินวันนั้น, มีหมู่ที่ผู้ใช้ขาดอย่างน้อย 1 หมู่ (ครบ 5 หมู่แล้ว → เมนูที่มี ≥ 3 หมู่),
 * คะแนนด้าน "ควรจำกัด" ต่ำ → ไม่เอาเมนูทอด. เรียง: โปรไฟล์ความชอบ → ครอบคลุมหมู่ที่ขาดมาก → หมู่มาก → menu_id (ผลคงที่)
 */
@Service
public class RecommendationService {

    private static final int BALANCED_MIN_GROUPS = 3;

    private final MenuFacts menus;
    private final RecommendableRecipes recommendable;
    private final PreferenceProfileService preferences;
    private final AnalysisRules rules;
    private final com.food.backend.service.allergy.AllergyService allergies;

    public RecommendationService(MenuFacts menus, RecommendableRecipes recommendable, PreferenceProfileService preferences,
                                 AnalysisRules rules,
            com.food.backend.service.allergy.AllergyService allergies) {
        this.allergies = allergies;
        this.menus = menus;
        this.recommendable = recommendable;
        this.preferences = preferences;
        this.rules = rules;
    }

    public List<UUID> pick(UUID userId, List<String> missing, int limitScore, Collection<UUID> eaten) {
        boolean avoidFried = limitScore < rules.props().scoring().avoidFriedBelow();
        Set<UUID> eatenSet = Set.copyOf(eaten);
        Map<String, Double> profile = preferences.profileFor(userId);
        Set<UUID> blocked = allergies.blockedMenus(userId);

        Comparator<Facts> order = Comparator
                .comparingDouble((Facts f) -> preferences.score(profile, f.tags())).reversed()
                .thenComparing(Comparator.comparingInt((Facts f) -> covered(f, missing)).reversed())
                .thenComparing(Comparator.comparingInt((Facts f) -> f.groups().size()).reversed())
                .thenComparing(Facts::id);

        return menus.allWithImage().values().stream()
                .filter(f -> !eatenSet.contains(f.id()))
                .filter(f -> !recommendable.isHidden(f.id()))
                .filter(f -> !blocked.contains(f.id()))   // อาหารที่แพ้
                .filter(f -> !(avoidFried && f.fried()))
                .filter(f -> missing.isEmpty() ? f.groups().size() >= BALANCED_MIN_GROUPS : covered(f, missing) > 0)
                .sorted(order)
                .limit(rules.props().recommendationCount())
                .map(Facts::id)
                .toList();
    }

    private static int covered(Facts f, List<String> missing) {
        return (int) missing.stream().filter(f.groups()::contains).count();
    }
}
