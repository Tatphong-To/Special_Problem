package com.food.backend.service.preference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.PreferenceProfileProperties;
import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.repository.UserRecipeLikeRepository.LikedTags;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PreferenceProfileServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-02T05:00:00Z");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PreferenceProfileService service = new PreferenceProfileService(null, null,
            new PreferenceProfileProperties(3, 1, 30), Clock.fixed(NOW, ZoneOffset.UTC), null);

    private static JsonNode tags(String... t) {
        return JSON.valueToTree(List.of(t));
    }

    private static LikedTags likedDaysAgo(double days, String... t) {
        return new LikedTags(tags(t), NOW.minusSeconds((long) (days * 86_400)).atOffset(ZoneOffset.UTC));
    }

    @Test
    void popupOnlyGivesBaseWeightPerTag() {
        Map<String, Double> p = service.fromPopup(List.of("noodle", "fried"));
        assertThat(p.keySet()).containsExactlyInAnyOrderElementsOf(
                FoodPreference.tagsFor(List.of("noodle", "fried")));
        assertThat(p.values()).allSatisfy(v -> assertThat(v).isEqualTo(3.0));
    }

    @Test
    void tagSharedByTwoKeysIsNotDoubled() {
        // "เมนูยำ" อยู่ทั้ง spicy และ sour → ยังเป็น 3 (ต่อ tag)
        assertThat(service.fromPopup(List.of("spicy", "sour"))).containsEntry("เมนูยำ", 3.0);
    }

    @Test
    void likesOfSameTagPullItAhead() {
        List<LikedTags> likes = List.of(
                likedDaysAgo(0, "เมนูต้ม", "เมนูไก่"),
                likedDaysAgo(0, "เมนูต้ม"),
                likedDaysAgo(0, "เมนูต้ม", "เมนูหมู"),
                likedDaysAgo(0, "เมนูต้ม"));
        Map<String, Double> p = service.compute(List.of("noodle"), likes, NOW);
        assertThat(p.get("เมนูต้ม")).isEqualTo(4.0);
        assertThat(p.get("เมนูต้ม")).isGreaterThan(p.get("เมนูเส้น")); // เอียงไปทางที่ถูกใจจริง แม้ไม่ได้เลือกใน pop-up
        assertThat(p.get("เมนูไก่")).isEqualTo(1.0);
    }

    @Test
    void likeThirtyDaysOldHasHalfWeight() {
        double today = service.likeWeight(likedDaysAgo(0, "x"), NOW);
        double month = service.likeWeight(likedDaysAgo(30, "x"), NOW);
        double twoMonths = service.likeWeight(likedDaysAgo(60, "x"), NOW);
        assertThat(today).isEqualTo(1.0);
        assertThat(month).isCloseTo(today / 2, within(1e-9));
        assertThat(twoMonths).isCloseTo(today / 4, within(1e-9));
    }

    @Test
    void changingPopupKeepsLikeContribution() {
        List<LikedTags> likes = List.of(likedDaysAgo(0, "เมนูทอด"), likedDaysAgo(0, "เมนูทอด"));
        Map<String, Double> before = service.compute(List.of("fried"), likes, NOW);
        Map<String, Double> after = service.compute(List.of("clean"), likes, NOW); // "ปรับความชอบ"
        assertThat(before.get("เมนูทอด")).isEqualTo(5.0);   // 3 (pop-up) + 2 like
        assertThat(after.get("เมนูทอด")).isEqualTo(2.0);    // pop-up หาย แต่ like ยังนับ
        assertThat(after.get("เมนูอาหารคลีน")).isEqualTo(3.0);
    }

    @Test
    void rankOrdersByScoreAndDropsZero() {
        record R(String name, JsonNode tags) {
        }
        Map<String, Double> p = Map.of("a", 3.0, "b", 1.0);
        List<R> ranked = service.rank(p, List.of(new R("none", tags("z")), new R("b", tags("b")),
                new R("ab", tags("a", "b")), new R("a", tags("a"))), R::tags);
        assertThat(ranked).extracting(R::name).containsExactly("ab", "a", "b");
    }
}
