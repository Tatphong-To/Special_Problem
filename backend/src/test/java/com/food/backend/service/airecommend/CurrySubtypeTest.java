package com.food.backend.service.airecommend;

import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "ขอเมนูแกง" (preference-subtypes: curry ใน soup_curry ที่รวม ต้ม/แกง/ซุป) — เดิมได้ต้มเล้ง/ต้มกระดูกหมูเท่ากับแกง
 * เพราะ "แกง" แปลงเป็นความชอบ soup_curry และเมนูต้มบางเมนูติด tag เมนูแกงด้วย. ตอนนี้คัดจากชื่อเมนูที่เป็นแกงก่อน
 */
class CurrySubtypeTest {

    private static final PoolBuilder POOL = new PoolBuilder(ConditionParserTest.PROPS);

    private static Menu menu(String name, List<String> tags, List<String> ings) {
        String text = (name + " " + String.join(" ", ings) + " " + String.join(" ", tags)).toLowerCase();
        return new Menu(UUID.nameUUIDFromBytes(name.getBytes()), name, name, "https://x/" + name.hashCode(),
                new LinkedHashSet<>(tags), List.of(), ings, text, text);
    }

    // ต้มเล้งติด tag เมนูแกงด้วย (เหมือนข้อมูลจริง) — ต้องไม่ถูกนับเป็นแกง
    private static final Menu TOM_LENG = menu("ต้มเล้งแซ่บ", List.of("เมนูต้ม", "เมนูแกง", "เมนูเผ็ด"), List.of("กระดูกหมู", "พริกขี้หนู"));
    private static final Menu TOM_YUM = menu("ต้มยำกุ้ง", List.of("เมนูต้ม", "เมนูเผ็ด"), List.of("กุ้ง", "พริกขี้หนู"));
    private static final Menu GAENG_PA = menu("แกงป่าหมู", List.of("เมนูแกง", "เมนูเผ็ด"), List.of("หมู", "พริกแกงป่า"));
    private static final Menu PANAENG = menu("พะแนงไก่", List.of("เมนูแกง"), List.of("ไก่", "กะทิ"));
    private static final Menu STIR_FRY = menu("ผัดพริกแกงหมู", List.of("เมนูผัด", "เมนูเผ็ด"), List.of("หมู", "พริกแกง"));
    private static final List<Menu> MENUS = List.of(TOM_LENG, TOM_YUM, GAENG_PA, PANAENG, STIR_FRY);

    private static Conditions c(String text, String... history) {
        return ConditionParserTest.P.parse(text, List.of(history));
    }

    private static Set<String> names(PoolBuilder.Pool p, List<Menu> menus) {
        Set<String> out = new HashSet<>();
        p.ids().forEach(id -> menus.stream().filter(m -> m.id().equals(id)).findFirst().ifPresent(m -> out.add(m.shortName())));
        return out;
    }

    @Test
    void curryWordSetsSubtypeOnlyWhenSoupIsNotAskedAndNotCurryPaste() {
        assertThat(c("ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ").subtypes()).containsExactly("curry");
        assertThat(c("ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ").preferenceKeys()).contains("soup_curry", "spicy");
        assertThat(c("อยากกินต้มหรือแกงก็ได้").subtypes()).isEmpty();   // ขอต้มด้วย → ไม่จำกัดแค่แกง
        assertThat(c("ขอแกงหรือซุป").subtypes()).isEmpty();
        assertThat(c("ขอเมนูผัดพริกแกง").subtypes()).isEmpty();         // พริกแกง = เครื่องปรุง
        assertThat(c("ไม่เอาแกง ขอผัด").subtypes()).isEmpty();           // ปฏิเสธ → ไม่ใช่ความชอบ
    }

    @Test
    void subtypeCarriesOverLikePreferencesAndIsReplacedByANewRequest() {
        assertThat(c("ขอเพิ่มอีก 2 เมนู", "ขอเมนูแกง").subtypes()).containsExactly("curry");
        assertThat(c("ไม่เอาหมู", "ขอเมนูแกง").subtypes()).containsExactly("curry");
        assertThat(c("ขอต้มยำ", "ขอเมนูแกง").subtypes()).isEmpty();      // เงื่อนไขบวกใหม่ → ของเดิมหาย
    }

    @Test
    void curryRequestPicksCurriesBeforeSoups() {
        var pool = POOL.build(MENUS, c("ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ"), List.of(), m -> 0);
        assertThat(names(pool, MENUS)).isNotEmpty().allMatch(n -> n.startsWith("แกง") || n.startsWith("พะแนง"))
                .doesNotContain("ต้มเล้งแซ่บ", "ต้มยำกุ้ง", "ผัดพริกแกงหมู");
        assertThat(pool.notices()).isEmpty();
        // ขอต้มด้วย → ใช้ทั้งความชอบตามเดิม
        assertThat(names(POOL.build(MENUS, c("ขอต้มหรือแกงเผ็ดๆ"), List.of(), m -> 0), MENUS)).contains("ต้มยำกุ้ง");
    }

    @Test
    void noCurryMatchingOtherConditionsFallsBackToSoupsWithNotice() {
        String notice = ConditionParserTest.PROPS.preferenceSubtypes().get(0).fallbackNotice();
        // แกงทุกเมนูมีหมู/ไก่ → "ไม่เอาหมู ไม่เอาไก่" เหลือแต่ต้ม
        var pool = POOL.build(MENUS, c("ขอเมนูแกง ไม่เอาหมู ไม่เอาไก่"), List.of(), m -> 0);
        assertThat(names(pool, MENUS)).contains("ต้มยำกุ้ง").doesNotContain("แกงป่าหมู", "พะแนงไก่");
        assertThat(pool.notices()).contains(notice);
        // ไม่มีเมนูแกงในระบบเลย → ต้ม + แจ้ง
        List<Menu> soups = List.of(TOM_LENG, TOM_YUM);
        var none = POOL.build(soups, c("ขอเมนูแกง"), List.of(), m -> 0);
        assertThat(names(none, soups)).isNotEmpty();
        assertThat(none.notices()).contains(notice);
    }
}
