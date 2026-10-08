package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * กองเมนูต่อมื้อจากข้อมูลจริง (อ่านอย่างเดียว): มื้อเป็นเงื่อนไขบังคับ + ข้อห้ามซ้อนกัน, กฎมื้อเช้า
 * (ไม่รวมอาหารจานเดียว, exclude-tags แบบกับข้าว, keep-tags/keep-name-patterns ชนะ exclude-tags แต่ไม่ชนะข้อห้ามผู้ใช้).
 * รายงานที่ target/meal-tag-report.txt
 */
@SpringBootTest
class MealTagDataTest {

    @Autowired MenuIndex index;
    @Autowired AiRecommendProperties props;

    private static final List<String> EXCLUSIONS = List.of("", "ไม่เอาหมู", "ไม่เผ็ด", "ไม่เอาของหวาน", "ไม่เอาหมู ไม่เผ็ด");

    private List<Menu> pool(PoolBuilder pb, ConditionParser parser, String exclusion, String meal) {
        Conditions c = parser.parse((exclusion + " ขอเมนูทั้งวัน").strip(), List.of()).forMeal(meal);
        return pb.build(index.menus().values(), c, List.of(), m -> 0, true).ids().stream().map(id -> index.menus().get(id)).toList();
    }

    private static Set<String> names(List<Menu> ms) {
        Set<String> out = new HashSet<>();
        ms.forEach(m -> out.add(m.shortName()));
        return out;
    }

    @Test
    void mealPoolsWithStackedExclusionsAreLargeEnough() throws Exception {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        StringBuilder report = new StringBuilder("ข้อห้าม | มื้อเช้า | มื้อกลางวัน | มื้อเย็น\n");
        for (String ex : EXCLUSIONS) {
            int b = pool(pb, parser, ex, "breakfast").size(), l = pool(pb, parser, ex, "lunch").size(), d = pool(pb, parser, ex, "dinner").size();
            report.append(ex.isEmpty() ? "(ไม่มี)" : ex).append(" | ").append(b).append(" | ").append(l).append(" | ").append(d).append('\n');
            assertThat(b).as("มื้อเช้า + " + ex).isGreaterThanOrEqualTo(15);
            assertThat(l).as("มื้อกลางวัน + " + ex).isGreaterThanOrEqualTo(15);
            assertThat(d).as("มื้อเย็น + " + ex).isGreaterThanOrEqualTo(15);
        }
        // เมนูที่ keep-name-patterns ดึงกลับเข้ามื้อเช้า (มี tag มื้อเช้า + มี exclude-tags + ไม่มี keep-tags)
        var mt = props.mealTimes().get("breakfast");
        List<Pattern> keep = mt.keepNamePatterns().stream().map(Pattern::compile).toList();
        List<String> pulled = index.menus().values().stream()
                .filter(m -> mt.tags().stream().anyMatch(m.tags()::contains))
                .filter(m -> mt.excludeTags().stream().anyMatch(m.tags()::contains))
                .filter(m -> mt.keepTags().stream().noneMatch(m.tags()::contains))
                .filter(m -> keep.stream().anyMatch(p -> p.matcher(m.shortName()).find()))
                .map(m -> m.shortName() + " " + m.tags()).sorted().toList();
        report.append("\nkeep-name-patterns ดึงกลับ ").append(pulled.size()).append(":\n").append(String.join("\n", pulled)).append('\n');
        Files.writeString(Path.of("target", "meal-tag-report.txt"), report, StandardCharsets.UTF_8);
    }

    @Test
    void breakfastRules() {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        assertThat(props.mealTimes().get("breakfast").tags()).doesNotContain("อาหารจานเดียว");
        Set<String> breakfast = names(pool(pb, parser, "", "breakfast"));
        // กับข้าวที่มี tag เมนูไข่ ไม่ใช่มื้อเช้า
        assertThat(breakfast).doesNotContain("แกงส้มชะอมกุ้ง");
        // tag เมนูอาหารเช้า ชนะ exclude-tags (ข้าวต้ม/โจ๊กมี tag เมนูต้ม)
        assertThat(breakfast).contains("ข้าวต้มหมูสับ", "ข้าวต้มกระดูกหมู", "โจ๊ก");
        // keep-name-patterns (^ไข่, ^ข้าวไข่ข้น) ชนะ exclude-tags
        assertThat(breakfast).contains("ไข่เจียวกุ้ง", "ไข่เจียวทรงเครื่อง", "ไข่ลูกเขย", "ไข่พะโล้", "ข้าวไข่ข้นกุ้ง");
        // ทุกเมนูที่มี tag เมนูอาหารเช้า (และไม่ติดข้อห้ามอื่น) อยู่ในกอง
        Set<String> tagged = new HashSet<>();
        index.menus().values().stream().filter(m -> m.tags().contains("เมนูอาหารเช้า"))
                .filter(m -> !pb.forbidden(m, parser.parse("ขอเมนูเช้า", List.of()), List.of())).forEach(m -> tagged.add(m.shortName()));
        assertThat(breakfast).containsAll(tagged);
    }

    @Test
    void keepRulesNeverOverrideUserExclusions() {
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, index.vocabulary());
        List<Menu> noPork = pool(pb, parser, "ไม่เอาหมู", "breakfast");
        assertThat(noPork).isNotEmpty().noneMatch(m -> m.foodText().contains("หมู"));
        // เมนูที่ชื่อขึ้นต้นด้วย keep pattern แต่มีหมู → ถูกตัดตามข้อห้ามผู้ใช้
        assertThat(names(noPork)).doesNotContain("ข้าวต้มหมูสับ", "ไข่พะโล้");
        List<Menu> noSpicy = pool(pb, parser, "ไม่เผ็ด", "breakfast");
        assertThat(noSpicy).noneMatch(m -> pb.matchesPreference(m, "spicy"));
        assertThat(names(noSpicy)).doesNotContain("ข้าวไข่ข้นต้มยำทะเล");
    }
}
