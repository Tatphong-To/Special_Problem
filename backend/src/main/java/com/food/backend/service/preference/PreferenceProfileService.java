package com.food.backend.service.preference;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.config.PreferenceProfileProperties;
import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.domain.user.User;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.repository.UserRecipeLikeRepository.LikedTags;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * โปรไฟล์ความชอบ = คะแนนต่อ tag ของ recipe (คำนวณทุกครั้ง ไม่เก็บลง DB):
 * <ul>
 *   <li>tag จากค่าใน pop-up (users.food_preferences → {@link FoodPreference} mapping) ได้ {@code popupWeight} ต่อ tag</li>
 *   <li>เมนูที่ถูกใจแต่ละเมนู: ทุก tag ของเมนูนั้น + {@code likeWeight × 0.5^(อายุวัน / likeHalfLifeDays)}
 *       → like ใหม่มีผลมากกว่า, ผู้ใช้ที่ถูกใจเยอะโปรไฟล์จะค่อยๆ เอียงไปทางเมนูที่ถูกใจจริง</li>
 * </ul>
 * ตัวเลือกที่ซ่อนอยู่ (app.non-meal.hidden-preferences เช่น sweet) ไม่มีผล — ค่าใน DB ยังอยู่.
 * "ปรับความชอบ" แก้แค่ค่า pop-up — ประวัติ like อยู่ครบ. guest ใช้ {@link #fromPopup} (ไม่มี like).
 * {@link #rank} ใช้กับรูปแบนเนอร์ และเตรียมไว้ให้การสุ่มเมนูรอบถัดไป.
 */
@Service
public class PreferenceProfileService {

    private static final double MILLIS_PER_DAY = 86_400_000d;

    private final UserRepository users;
    private final UserRecipeLikeRepository likes;
    private final PreferenceProfileProperties props;
    private final Clock clock;
    private final RecommendableRecipes recommendable;
    private com.food.backend.service.recipe.RecipeOverrides overrides;

    /** @param recommendable null = ไม่มีตัวเลือกที่ซ่อน (เทสต์) */
    public PreferenceProfileService(UserRepository users, UserRecipeLikeRepository likes,
                                    PreferenceProfileProperties props, Clock clock, RecommendableRecipes recommendable) {
        this.users = users;
        this.likes = likes;
        this.props = props;
        this.clock = clock;
        this.recommendable = recommendable;
    }

    /** tag ที่แอดมินทับ (recipe_override) ใช้แทน tag ต้นทางของเมนูที่ถูกใจ — ไม่มี (เทสต์) = tag ต้นทาง */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setOverrides(com.food.backend.service.recipe.RecipeOverrides overrides) {
        this.overrides = overrides;
    }

    /** ตัวเลือกความชอบที่ซ่อนอยู่ตอนนี้ (หน้าตั้งค่าแอดมินเปลี่ยนได้ทันที) */
    private Set<String> ignoredKeys() {
        return recommendable == null ? Set.of() : Set.copyOf(recommendable.hiddenPreferences());
    }

    /** โปรไฟล์ของผู้ใช้ที่ login (pop-up + like ทั้งหมด) */
    @Transactional(readOnly = true)
    public Map<String, Double> profileFor(UUID userId) {
        User user = users.findById(userId).orElseThrow(() -> new NotFoundException("user"));
        List<LikedTags> liked = likes.findLikedTags(userId);
        if (overrides != null) {
            liked = liked.stream().map(l -> new LikedTags(l.menuId(), overrides.tags(l.menuId(), l.tags()), l.likedAt())).toList();
        }
        return compute(user.getFoodPreferences(), liked, clock.instant());
    }

    /** โปรไฟล์จากค่า pop-up อย่างเดียว (guest / ผู้ใช้ใหม่) */
    public Map<String, Double> fromPopup(Collection<String> preferenceKeys) {
        return compute(preferenceKeys, List.of(), clock.instant());
    }

    Map<String, Double> compute(Collection<String> preferenceKeys, List<LikedTags> liked, Instant now) {
        Map<String, Double> scores = new HashMap<>();
        List<String> keys = preferenceKeys == null ? List.of()
                : preferenceKeys.stream().filter(k -> !ignoredKeys().contains(k)).toList();
        for (String tag : FoodPreference.tagsFor(keys)) {
            scores.put(tag, props.popupWeight());
        }
        for (LikedTags like : liked) {
            double weight = likeWeight(like, now);
            forEachTag(like.tags(), tag -> scores.merge(tag, weight, Double::sum));
        }
        return scores;
    }

    /** น้ำหนักของ like ณ เวลา now (half-life) */
    double likeWeight(LikedTags like, Instant now) {
        double ageDays = Math.max(0, Duration.between(like.likedAt().toInstant(), now).toMillis() / MILLIS_PER_DAY);
        return props.likeWeight() * Math.pow(0.5, ageDays / props.likeHalfLifeDays());
    }

    /** คะแนนของเมนู = ผลรวมคะแนนของ tag ที่เมนูมี */
    public double score(Map<String, Double> profile, JsonNode tags) {
        double[] sum = {0};
        forEachTag(tags, tag -> sum[0] += profile.getOrDefault(tag, 0d));
        return sum[0];
    }

    /**
     * เรียงรายการตามคะแนนโปรไฟล์ (มาก → น้อย) เฉพาะที่คะแนน > 0. คะแนนเท่ากันสุ่มลำดับ (ไม่ได้รูปเดิมทุกครั้ง)
     */
    public <T> List<T> rank(Map<String, Double> profile, List<T> items, Function<T, JsonNode> tagsOf) {
        List<T> shuffled = new ArrayList<>(items);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());
        Map<T, Double> scoreOf = new HashMap<>();
        shuffled.forEach(item -> scoreOf.put(item, score(profile, tagsOf.apply(item))));
        return shuffled.stream()
                .filter(item -> scoreOf.get(item) > 0)
                .sorted(Comparator.comparingDouble((T item) -> scoreOf.get(item)).reversed()) // stable → ties คงลำดับสุ่ม
                .toList();
    }

    private static void forEachTag(JsonNode tags, java.util.function.Consumer<String> action) {
        if (tags != null && tags.isArray()) {
            tags.forEach(t -> {
                if (t.isTextual()) {
                    action.accept(t.asText());
                }
            });
        }
    }
}
