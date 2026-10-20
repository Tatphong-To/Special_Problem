package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ความชอบของเมนูจากข้อมูลจริง (อ่านอย่างเดียว): เทียบ "ชื่อเมนูสั้น" (preference-name-words) กับวิธีเดิม (ชื่อบทความเต็ม).
 * เขียนรายงานก่อน/หลังต่อความชอบไว้ที่ target/preference-name-report.txt
 */
@SpringBootTest
class PreferenceNameMatchDataTest {

    @Autowired MenuIndex index;
    @Autowired AiRecommendProperties props;

    /** วิธีเดิม: tag หรือคำใน preference-words อยู่ใน "ชื่อบทความเต็ม" */
    private boolean oldMatch(Menu m, FoodPreference fp) {
        return fp.tags().stream().anyMatch(m.tags()::contains)
                || props.preferenceWords().getOrDefault(fp.key(), List.of()).stream()
                .anyMatch(w -> m.menuName().toLowerCase(Locale.ROOT).contains(w));
    }

    private Menu byShortName(String name) {
        return index.menus().values().stream().filter(m -> m.shortName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("ไม่มีเมนู " + name + " ในข้อมูล"));
    }

    @Test
    void beforeAfterPerPreference() throws Exception {
        PoolBuilder pb = new PoolBuilder(props);
        Collection<Menu> menus = index.menus().values();
        StringBuilder report = new StringBuilder("ความชอบ | ก่อน | หลัง | กลับมา (ไม่ถูกนับแล้ว) | ใหม่ (ถูกนับเพิ่ม)\n");
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (FoodPreference fp : FoodPreference.values()) {
            List<String> released = new ArrayList<>(), added = new ArrayList<>();
            int before = 0, after = 0;
            for (Menu m : menus) {
                boolean o = oldMatch(m, fp), n = pb.matchesPreference(m, fp.key());
                if (o) before++;
                if (n) after++;
                if (o && !n) released.add(m.shortName());
                if (!o && n) added.add(m.shortName());
            }
            Collections.sort(released);
            Collections.sort(added);
            counts.put(fp.key(), new int[]{before, after, added.size()});
            report.append(fp.key()).append(" | ").append(before).append(" | ").append(after).append(" | ")
                    .append(released.size()).append(": ").append(String.join(", ", released)).append(" | ")
                    .append(added.size()).append(": ").append(String.join(", ", added)).append('\n');
        }
        // ต่อคำของ spicy/sour: จำนวนเมนูที่ชื่อสั้นตรง, ตัวอย่าง 3 ชื่อ, ในนั้นเป็นเมนูประเภทพิเศษ (เครื่องดื่ม/ค็อกเทล/...) กี่รายการ
        report.append("\nคำ | ความชอบ | ตรง | ตัวอย่าง | เป็นเครื่องดื่ม/ประเภทพิเศษ\n");
        for (String key : List.of("spicy", "sour")) {
            for (String w : props.preferenceNameWords().get(key)) {
                List<Menu> hit = menus.stream().filter(m -> m.shortName().toLowerCase(Locale.ROOT).contains(w)).toList();
                List<String> special = hit.stream().filter(m -> !pb.categoriesOf(m).isEmpty())
                        .map(m -> m.shortName() + pb.categoriesOf(m)).toList();
                report.append(w).append(" | ").append(key).append(" | ").append(hit.size()).append(" | ")
                        .append(String.join(", ", hit.stream().map(Menu::shortName).sorted().limit(3).toList())).append(" | ")
                        .append(special.size()).append(special.isEmpty() ? "" : ": " + String.join(", ", special)).append('\n');
            }
        }
        // ความชอบที่ไม่ได้เพิ่มคำชื่ออาหาร: ชื่อสั้นเป็นส่วนของชื่อเต็ม + คำใหม่เป็นส่วนย่อยของคำเดิม → ไม่มีเมนูถูกนับเพิ่ม
        // (spicy/sour เพิ่มชื่ออาหาร เช่น ต้มยำ กะเพรา แกงส้ม → นับเพิ่มได้)
        counts.forEach((k, c) -> { if (!Set.of("spicy", "sour").contains(k)) assertThat(c[2]).as(k + " added").isZero(); });
        // spicy กลับมาใกล้ของเดิม (เดิมนับจากคำโปรยด้วย)
        assertThat(counts.get("spicy")[1]).isGreaterThanOrEqualTo(140);
        // เขียนรายการเมนูที่ตรงคำสั้น/กว้างทั้งหมดไว้ตรวจด้วยตา
        for (String w : List.of("ยำ", "มะนาว", "น้ำพริก")) {
            report.append("\nทั้งหมดที่ตรง \"").append(w).append("\": ").append(String.join(", ", menus.stream()
                    .map(Menu::shortName).filter(n -> n.contains(w)).sorted().toList()));
        }
        Files.writeString(Path.of("target", "preference-name-report.txt"), report, StandardCharsets.UTF_8);
    }

    @Test
    void notSweetSavouryDishesStayButSweetTagsStillExcluded() {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        Conditions noSweet = parser.parse("ไม่เอาของหวาน", List.of());
        assertThat(noSweet.excludePreferenceKeys()).containsExactly("sweet");
        for (String savoury : List.of("แกงเขียวหวานไก่", "ผัดเปรี้ยวหวานกุ้ง", "ผัดเปรี้ยวหวานไก่กรอบ", "ขนมจีนน้ำยาปู", "ต้มโคล้ง",
                "ขนมจีบหมูเด้ง", "หมูหวาน")) {
            assertThat(pb.forbidden(byShortName(savoury), noSweet, List.of())).as(savoury).isFalse();
        }
        var sweet = FoodPreference.fromKey("sweet").orElseThrow();
        List<Menu> tagged = index.menus().values().stream().filter(m -> sweet.tags().stream().anyMatch(m.tags()::contains)).toList();
        assertThat(tagged).isNotEmpty().allMatch(m -> pb.forbidden(m, noSweet, List.of()));
        // ขนมที่ไม่มี tag แต่ชื่อเป็นขนมหวานจริง ยังถูกตัด — เปิด app.non-meal.exclude แล้วไม่อยู่ในชุดเมนูเลย (ซ่อนจากการแนะนำ)
        index.menus().values().stream().filter(m -> m.shortName().equals("ขนมโตเกียว")).findFirst()
                .ifPresent(m -> assertThat(pb.forbidden(m, noSweet, List.of())).isTrue());
    }

    @Test
    void notSpicyDoesNotExcludeByBlurbWords() {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        Conditions notSpicy = parser.parse("ไม่เผ็ด", List.of());
        assertThat(notSpicy.excludePreferenceKeys()).containsExactly("spicy");
        var spicy = FoodPreference.fromKey("spicy").orElseThrow();
        // เมนูที่ "แซ่บ/เผ็ด" อยู่แค่ในคำโปรย (ไม่มีในชื่อสั้น ไม่มี tag เผ็ด) → ไม่ถูกตัดแล้ว
        List<Menu> blurbOnly = index.menus().values().stream()
                .filter(m -> spicy.tags().stream().noneMatch(m.tags()::contains))
                .filter(m -> props.preferenceNameWords().get("spicy").stream().noneMatch(w -> m.shortName().contains(w)))
                .filter(m -> m.menuName().contains("แซ่บ"))
                .filter(m -> pb.categoriesOf(m).isEmpty())          // ซอส/ผลไม้อบแห้ง ... ถูกตัดด้วยประเภทเมนูอยู่แล้ว
                .toList();
        assertThat(blurbOnly).isNotEmpty().noneMatch(m -> pb.forbidden(m, notSpicy, List.of()));
        // เมนูที่ชื่อสั้นบอกว่าเผ็ด ยังถูกตัด
        index.menus().values().stream().filter(m -> m.shortName().contains("ผัดเผ็ด")).findFirst()
                .ifPresent(m -> assertThat(pb.forbidden(m, notSpicy, List.of())).isTrue());
    }

    private List<String> poolNames(PoolBuilder pb, Conditions c, boolean strict) {
        return pb.build(index.menus().values(), c, List.of(), m -> 0, strict).ids().stream()
                .map(id -> index.menus().get(id).shortName()).toList();
    }

    @Test
    void notSpicyAndNotSourNeverReturnThoseDishesSingleOrMultiMeal() {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        List<String> spicyDishes = List.of("ต้มยำ", "กะเพรา", "แกงป่า", "คั่วกลิ้ง", "ขี้เมา", "หม่าล่า",
                "ผัดฉ่า", "ราดพริก", "จัมปง", "น้ำพริก");
        Conditions single = parser.parse("ไม่เผ็ด", List.of());
        Conditions multi = parser.parse("ไม่เผ็ด ขอเมนูเที่ยงกับเย็น", List.of());
        assertThat(multi.meals()).containsExactly("lunch", "dinner");
        List<String> got = new ArrayList<>(poolNames(pb, single, false));
        assertThat(got).isNotEmpty();
        for (String meal : multi.meals()) got.addAll(poolNames(pb, multi.forMeal(meal), true));
        for (String d : spicyDishes) assertThat(got).as(d).noneMatch(n -> n.contains(d));

        Conditions notSour = parser.parse("ไม่เปรี้ยว", List.of());
        Conditions notSourMulti = parser.parse("ไม่เปรี้ยว ขอเมนูทั้งวัน", List.of());
        List<String> sour = new ArrayList<>(poolNames(pb, notSour, false));
        for (String meal : notSourMulti.meals()) sour.addAll(poolNames(pb, notSourMulti.forMeal(meal), true));
        assertThat(sour).isNotEmpty().noneMatch(n -> n.contains("ต้มยำ") || n.contains("แกงส้ม"));
    }

    @Test
    void sweetCravingStillParsedAsSweet() {
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        assertThat(parser.parse("อยากกินหวานๆ", List.of()).preferenceKeys()).containsExactly("sweet");
    }
}
