package com.food.backend.service.random;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.PreferenceProfileProperties;
import com.food.backend.config.RandomPickProperties;
import com.food.backend.repository.RecipeRepository.BannerCandidate;
import com.food.backend.service.preference.PreferenceProfileService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class RandomMenuPickerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final PreferenceProfileService PROFILES = new PreferenceProfileService(null, null,
            new PreferenceProfileProperties(3, 1, 30), Clock.systemUTC(), null);

    private static RandomMenuPicker picker(long seed, double explore) {
        return new RandomMenuPicker(PROFILES, new RandomPickProperties(explore, 7, true, 7), new Random(seed));
    }

    private static BannerCandidate c(String name, String image, String... tags) {
        return new BannerCandidate(UUID.nameUUIDFromBytes(name.getBytes()), name, image, JSON.valueToTree(List.of(tags)), null);
    }

    private static final List<BannerCandidate> MENU = List.of(
            c("noodle1", "a.jpg", "เมนูเส้น"), c("noodle2", "b.jpg", "เมนูเส้น", "เมนูหมู"),
            c("fried1", "c.jpg", "เมนูทอด"), c("fried2", "d.jpg", "เมนูทอด"),
            c("soup1", "e.jpg", "เมนูต้ม"), c("plain1", "f.jpg", "เมนูทำง่าย"),
            c("dessert1", "g.jpg", "เมนูของหวาน"), c("noimg", null, "เมนูเส้น"), c("blankimg", " ", "เมนูเส้น"));

    @Test
    void sameSeedSameResult() {
        Map<String, Double> p = PROFILES.fromPopup(List.of("noodle"));
        List<String> a = IntStream.range(0, 20).mapToObj(i -> picker(42, 0.2).pick(MENU, p, List.of("noodle"), Set.of())
                .orElseThrow().name()).toList();
        List<String> b = IntStream.range(0, 20).mapToObj(i -> picker(42, 0.2).pick(MENU, p, List.of("noodle"), Set.of())
                .orElseThrow().name()).toList();
        assertThat(a).isEqualTo(b);
    }

    @Test
    void neverPicksRecipesWithoutImage() {
        RandomMenuPicker pk = picker(1, 1.0); // explore 100% = สุ่มเท่ากันทุกเมนู
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            seen.add(pk.pick(MENU, Map.of(), List.of("sweet"), Set.of()).orElseThrow().name());
        }
        assertThat(seen).doesNotContain("noimg", "blankimg").contains("noodle1", "dessert1");
    }

    @Test
    void likedTagIsPickedMoreOften() {
        // โปรไฟล์ที่ถูกใจเมนูทอดเยอะ (คะแนนทอด 6 vs อื่นๆ 0)
        Map<String, Double> profile = Map.of("เมนูทอด", 6.0, "เมนูเส้น", 1.0);
        RandomMenuPicker pk = picker(7, 0.2);
        int fried = 0;
        for (int i = 0; i < 1000; i++) {
            if (pk.pick(MENU, profile, List.of("fried"), Set.of()).orElseThrow().name().startsWith("fried")) fried++;
        }
        // ทอด 2 เมนูจาก 6 (ไม่รวมของหวาน/ไม่มีรูป) → สุ่มมั่วได้ ~33%; ถ่วงน้ำหนักต้องได้มากกว่ามาก
        assertThat(fried).isGreaterThan(650);
        assertThat(fried).isLessThan(1000); // explore 20% ยังได้เมนูอื่นบ้าง
    }

    @Test
    void noMatchingTagFallsBackToUniform() {
        Set<String> seen = new HashSet<>();
        RandomMenuPicker pk = picker(3, 0.0);
        for (int i = 0; i < 300; i++) {
            seen.add(pk.pick(MENU, PROFILES.fromPopup(List.of("salty")), List.of("salty"), Set.of()).orElseThrow().name());
        }
        assertThat(seen).hasSize(6); // ทุกเมนูที่มีรูป ยกเว้นของหวาน
    }

    @Test
    void recentAreExcludedAndRuleRelaxesWhenNothingLeft() {
        Set<UUID> recent = MENU.stream().filter(x -> !x.name().equals("soup1")).map(BannerCandidate::id)
                .collect(Collectors.toSet());
        RandomMenuPicker pk = picker(5, 0.2);
        for (int i = 0; i < 50; i++) {
            assertThat(pk.pick(MENU, Map.of(), List.of("noodle"), recent).orElseThrow().name()).isEqualTo("soup1");
        }
        Set<UUID> all = new HashSet<>();
        MENU.forEach(x -> all.add(x.id()));
        assertThat(pk.pick(MENU, Map.of(), List.of("noodle"), all)).isPresent(); // ไม่เหลือ → ผ่อนกฎ
    }

    @Test
    void dessertsOnlyWhenSweetChosen() {
        RandomMenuPicker pk = picker(9, 1.0);
        List<String> without = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            without.add(pk.pick(MENU, Map.of(), List.of("noodle"), Set.of()).orElseThrow().name());
        }
        assertThat(without).doesNotContain("dessert1");
        boolean sweetGetsDessert = IntStream.range(0, 1000)
                .anyMatch(i -> pk.pick(MENU, Map.of(), List.of("sweet"), Set.of()).orElseThrow().name().equals("dessert1"));
        assertThat(sweetGetsDessert).isTrue();
    }

    @Test
    void emptyWhenNothingToPick() {
        assertThat(picker(1, 0.2).pick(List.of(c("x", null, "เมนูเส้น")), Map.of(), List.of(), Set.of())).isEmpty();
    }
}
