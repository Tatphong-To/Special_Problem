package com.food.backend.service.random;

import com.food.backend.config.RandomPickProperties;
import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.repository.RecipeRepository.BannerCandidate;
import com.food.backend.service.preference.PreferenceProfileService;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * เลือกเมนู 1 เมนูจากผู้สมัคร (เฉพาะที่มีรูป):
 * <ol>
 *   <li>ไม่ได้เลือก "sweet" → ตัดเมนูกลุ่มของหวาน (tag ของ {@link FoodPreference#SWEET})</li>
 *   <li>ตัดเมนูที่สุ่มได้ในช่วง recentDays — ตัดแล้วไม่เหลือ → ผ่อนกฎ (ใช้ชุดก่อนตัด)</li>
 *   <li>โอกาส exploreRate → สุ่มเท่ากันทุกเมนู (เจอเมนูใหม่ๆ)</li>
 *   <li>ไม่งั้นสุ่มถ่วงน้ำหนักตามคะแนนโปรไฟล์ (ผลรวมคะแนน tag); ไม่มีเมนูไหนได้คะแนน → สุ่มเท่ากัน</li>
 * </ol>
 * ใช้ {@link Random} ที่ inject มา → เทสต์กำหนด seed ได้ผลแน่นอน.
 */
@Component
public class RandomMenuPicker {

    private static final Set<String> DESSERT_TAGS = Set.copyOf(FoodPreference.SWEET.tags());

    private final PreferenceProfileService profiles;
    private final RandomPickProperties props;
    private final Random random;

    public RandomMenuPicker(PreferenceProfileService profiles, RandomPickProperties props, Random menuRandom) {
        this.profiles = profiles;
        this.props = props;
        this.random = menuRandom;
    }

    /**
     * @param popupKeys ค่าจาก pop-up (ใช้ตัดสินเรื่องของหวาน)
     * @param recent    recipe ที่เพิ่งสุ่มได้ (ไม่อยากให้ซ้ำ)
     * @return empty เมื่อไม่มีเมนูให้เลือกเลย
     */
    public Optional<BannerCandidate> pick(List<BannerCandidate> candidates, Map<String, Double> profile,
                                          Collection<String> popupKeys, Set<UUID> recent) {
        List<BannerCandidate> pool = candidates.stream()
                .filter(c -> c.imageUrl() != null && !c.imageUrl().isBlank())
                .toList();
        boolean wantsSweet = popupKeys != null && popupKeys.contains(FoodPreference.SWEET.key());
        if (props.excludeDessertsUnlessSweet() && !wantsSweet) {
            pool = pool.stream().filter(c -> !isDessert(c)).toList();
        }
        List<BannerCandidate> fresh = pool.stream().filter(c -> !recent.contains(c.id())).toList();
        if (!fresh.isEmpty()) {
            pool = fresh;
        }
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        if (random.nextDouble() < props.exploreRate()) {
            return Optional.of(pool.get(random.nextInt(pool.size())));
        }
        double[] weights = new double[pool.size()];
        double total = 0;
        for (int i = 0; i < pool.size(); i++) {
            weights[i] = Math.max(0, profiles.score(profile, pool.get(i).tags()));
            total += weights[i];
        }
        if (total <= 0) {
            return Optional.of(pool.get(random.nextInt(pool.size())));
        }
        double r = random.nextDouble() * total;
        for (int i = 0; i < pool.size(); i++) {
            r -= weights[i];
            if (r < 0) {
                return Optional.of(pool.get(i));
            }
        }
        return Optional.of(pool.get(pool.size() - 1)); // กันปัดเศษ
    }

    static boolean isDessert(BannerCandidate c) {
        if (c.tags() == null || !c.tags().isArray()) return false;
        for (var t : c.tags()) {
            if (DESSERT_TAGS.contains(t.asText())) return true;
        }
        return false;
    }
}
