package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** กฎมังสวิรัติ / เจ (ai-recommend-rules.yml diets) กับข้อมูลเมนูจริง (อ่านอย่างเดียว) — รายชื่อที่ target/diet-report.txt */
@SpringBootTest
class DietDataTest {

    @Autowired MenuIndex index;
    @Autowired AiRecommendProperties props;
    @Autowired com.food.backend.service.recipe.RecommendableRecipes recommendable;

    /** ประเภทที่ production ซ่อน (app_setting non-meal.categories บน VPS, 2026-10-24) — dev ในเครื่องไม่ซ่อนของหวาน */
    private static final java.util.Set<String> PRODUCTION_HIDDEN = java.util.Set.of("ขนมขบเคี้ยว", "ของหวาน", "ค็อกเทล", "เครื่องดื่ม");

    /** วัตถุดิบ/ชื่อที่เห็นชัดว่าไม่ใช่มังสวิรัติ — ตรวจแยกจากกฎ (กันกฎหลวมโดยไม่รู้ตัว) */
    private static final List<String> MEAT = List.of("หมูสับ", "หมูสามชั้น", "เนื้อหมู", "อกไก่", "สะโพกไก่", "เนื้อวัว", "กุ้ง",
            "ปลาทู", "ปลาหมึก", "น้ำปลา", "กะปิ", "ซอสหอยนางรม", "เบคอน", "เปปเปอโรนี", "ดาชิ", "ไส้แห้ง", "รถด่วน",
            "พริกแกงเผ็ด", "ซอสยากิโซบะ", "วิงซ์แซ่บ", "ช่อม่วง");

    private List<Menu> pool(String message) {
        PoolBuilder pb = new PoolBuilder(props);
        Conditions c = new ConditionParser(props, index.vocabulary()).parse(message, List.of());
        return pb.build(index.menus().values(), c, List.of(), m -> 0).ids().stream().map(index.menus()::get).toList();
    }

    private static boolean has(Menu m, Collection<String> words) {
        return words.stream().anyMatch(w -> m.shortName().contains(w) || m.ingredients().stream().anyMatch(i -> i.contains(w)));
    }

    @Test
    void vegetarianPoolHasNoMeat() throws Exception {
        List<Menu> veg = pool("ขอเมนูมังสวิรัติ");
        List<Menu> jay = pool("ขออาหารเจ");
        java.util.function.Predicate<Menu> prod = m -> {
            String cat = recommendable.nonMealCategory(m.id());   // มื้ออาหาร = null
            return cat == null || !PRODUCTION_HIDDEN.contains(cat);
        };
        long vegProd = veg.stream().filter(prod).count();
        long jayProd = jay.stream().filter(prod).count();
        StringBuilder report = new StringBuilder("dev (ไม่ซ่อนของหวาน): มังสวิรัติ " + veg.size() + ", เจ " + jay.size() + "\n"
                + "production (ซ่อน " + new java.util.TreeSet<>(PRODUCTION_HIDDEN) + "): มังสวิรัติ " + vegProd + ", เจ " + jayProd + "\n"
                + "(ประเภท | เมนู | บน production | วัตถุดิบ)\n");
        for (Menu m : veg) {
            report.append(jay.contains(m) ? "เจ+มัง" : "มัง").append(" | ").append(m.shortName()).append(" | ")
                    .append(prod.test(m) ? "แสดง" : "ซ่อน").append(" | ").append(String.join(", ", m.ingredients())).append('\n');
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("target", "diet-report.txt"), report,
                java.nio.charset.StandardCharsets.UTF_8);
        assertThat(veg).hasSizeGreaterThanOrEqualTo(10);
        veg.forEach(m -> assertThat(has(m, MEAT)).as(m.shortName() + " " + m.ingredients()).isFalse());
    }

    @Test
    void jayIsStricterThanVegetarian() {
        PoolBuilder pb = new PoolBuilder(props);
        List<Menu> veg = pool("ขอเมนูมังสวิรัติ");
        List<Menu> jay = pool("ขออาหารเจ");
        assertThat(jay).isNotEmpty();
        assertThat(veg).containsAll(jay);
        jay.forEach(m -> assertThat(has(m, List.of("ไข่ไก่", "กระเทียม", "หอมแดง", "นมสด", "เนยจืด", "น้ำผึ้ง")))
                .as(m.shortName() + " " + m.ingredients()).isFalse());
        // เมนูมังสวิรัติที่มีไข่: ผ่านมังสวิรัติ แต่ไม่ผ่านเจ
        veg.stream().filter(m -> m.ingredients().stream().anyMatch(i -> i.startsWith("ไข่"))).findFirst()
                .ifPresent(m -> assertThat(pb.violatesDiet(m, "jay")).as(m.shortName()).isTrue());
    }

    @Test
    void articleTitleWordsDoNotBlock() {
        // ชื่อบทความมีคำโปรย "เนื้อ…" ได้ (เช่น "เนื้อละมุน") — ใช้ชื่อเมนูสั้นและวัตถุดิบเท่านั้น
        PoolBuilder pb = new PoolBuilder(props);
        Menu m = new Menu(java.util.UUID.randomUUID(), "มันเผาญี่ปุ่น หอมหวาน เนื้อละมุน", "มันเผาญี่ปุ่น", null,
                java.util.Set.of(), List.of(), List.of("มันหวานญี่ปุ่น", "เกลือ"), "", "");
        assertThat(pb.violatesDiet(m, "vegetarian")).isFalse();
        Menu egg = new Menu(java.util.UUID.randomUUID(), "ไข่เจียว", "ไข่เจียว", null, java.util.Set.of(), List.of(),
                List.of("ไข่ไก่", "ซีอิ๊วขาว"), "", "");
        assertThat(pb.violatesDiet(egg, "vegetarian")).isFalse();
        assertThat(pb.violatesDiet(egg, "jay")).isTrue();
        Menu salted = new Menu(java.util.UUID.randomUUID(), "ยำไข่เค็ม", "ยำไข่เค็ม", null, java.util.Set.of(), List.of(),
                List.of("ไข่เค็ม", "ไข่เยี่ยวม้า", "หอมใหญ่", "มะนาว"), "", "");
        assertThat(pb.violatesDiet(salted, "vegetarian")).as("ไข่เค็ม/ไข่เยี่ยวม้า = ไข่เป็ด").isFalse();
        assertThat(pb.violatesDiet(salted, "jay")).isTrue();
        Menu roe = new Menu(java.util.UUID.randomUUID(), "ข้าวผัดไข่ปู", "ข้าวผัดไข่ปู", null, java.util.Set.of(), List.of(),
                List.of("ข้าวสวย", "ไข่ปู"), "", "");
        assertThat(pb.violatesDiet(roe, "vegetarian")).isTrue();
    }

    private static Menu menu(String name, String... ingredients) {
        return new Menu(java.util.UUID.randomUUID(), name, name, null, java.util.Set.of(), List.of(), List.of(ingredients), "", "");
    }

    @Test
    void ownerDecisions20261024() {
        PoolBuilder pb = new PoolBuilder(props);
        // ไส้สัตว์ (เฉพาะคำที่ระบุ) — ไส้ขนมไม่ตัด
        assertThat(pb.violatesDiet(menu("ลูกรอก", "ไข่ไก่", "ไส้แห้ง"), "vegetarian")).isTrue();
        assertThat(pb.violatesDiet(menu("ขนมปังไส้ทะลัก", "แป้งขนมปัง", "ไส้สังขยา", "ไส้ครีม"), "vegetarian")).isFalse();
        // แมลง
        for (String insect : List.of("รถด่วน", "หนอนไม้ไผ่", "ดักแด้", "จิ้งหรีด", "ตั๊กแตน", "แมลงทับ", "ไข่มดแดง")) {
            assertThat(pb.violatesDiet(menu("ทอด", insect, "เกลือ"), "vegetarian")).as(insect).isTrue();
            assertThat(pb.violatesDiet(menu("ทอด", insect, "เกลือ"), "jay")).as(insect).isTrue();
        }
        // พริกแกง (ยกเว้นพริกแกงเจ), ซอสที่มีส่วนผสมจากสัตว์
        assertThat(pb.violatesDiet(menu("ทอดมันหัวปลี", "หัวปลี", "พริกแกงเผ็ด"), "vegetarian")).isTrue();
        assertThat(pb.violatesDiet(menu("แกงเขียวหวานเจ", "เต้าหู้", "น้ำพริกแกงเจ"), "vegetarian")).isFalse();
        assertThat(pb.violatesDiet(menu("ยากิโซบะปัง", "ขนมปัง", "ซอสยากิโซบะ"), "vegetarian")).isTrue();
        assertThat(pb.violatesDiet(menu("พริกทอด", "พริกแห้ง", "ผงปรุงรสวิงซ์แซ่บ"), "jay")).isTrue();
        assertThat(pb.violatesDiet(menu("สลัด", "ผักสลัด", "ซอสเวอร์เชสเตอร์"), "vegetarian")).isTrue();
        // ผงปรุงรส / น้ำซุป ไม่ระบุชนิด: ไม่ห้าม (แจ้งแทน)
        assertThat(pb.violatesDiet(menu("กุยช่ายทอด", "ใบกุยช่าย", "ผงปรุงรส"), "vegetarian")).isFalse();
        assertThat(pb.violatesDiet(menu("ซุปผักปวยเล้ง", "ผักปวยเล้ง", "น้ำซุป"), "vegetarian")).isFalse();
        // ขนมช่อม่วง: ตัดด้วยชื่อ (ข้อมูลไม่ระบุไส้เนื้อสัตว์)
        assertThat(pb.violatesDiet(menu("ขนมช่อม่วง", "แป้งข้าวเจ้า", "หอมเจียว"), "vegetarian")).isTrue();
        assertThat(pb.violatesDiet(menu("ขนมช่อม่วง", "แป้งข้าวเจ้า"), "jay")).isTrue();
        // มันเทศไข่ = พันธุ์มันเทศ ไม่ใช่ไข่
        assertThat(pb.violatesDiet(menu("ขนมมันเทศ", "มันเทศไข่", "แป้งมันสำปะหลัง", "กะทิ"), "jay")).isFalse();
        // ชื่อ "ขนมไข่เต่า" (ทรงไข่เต่า ไม่มีไข่) ยังถูกตัดด้วยชื่อสำหรับเจ — ยังไม่มี except ของชื่อนี้ (รอเจ้าของตัดสิน)
        assertThat(pb.violatesDiet(menu("ขนมไข่เต่า", "มันเทศไข่", "แป้งมันสำปะหลัง", "กะทิ"), "jay")).isTrue();
    }

    @Test
    void fewMenusNotice() {
        // รายการเมนูจำลองน้อยกว่า diet-few-menus → แจ้งทุกครั้ง; ข้อมูลจริงของมังสวิรัติมีพอ → ไม่แจ้ง
        PoolBuilder pb = new PoolBuilder(props);
        ConditionParser parser = new ConditionParser(props, List.of());
        List<Menu> few = new java.util.ArrayList<>();
        for (int i = 0; i < props.dietFewMenus() - 1; i++) {
            few.add(new Menu(java.util.UUID.randomUUID(), "ผัดผักรวม " + i, "ผัดผักรวม " + i, null, java.util.Set.of(),
                    List.of(), List.of("กะหล่ำปลี", "แครอท", "ซีอิ๊วขาว"), "", ""));
        }
        String jay = String.format(props.dietFewNotice(), "เจ");
        String veg = String.format(props.dietFewNotice(), "มังสวิรัติ");
        assertThat(pb.build(few, parser.parse("ขออาหารเจ", List.of()), List.of(), m -> 0).notices()).contains(jay);
        assertThat(pb.build(few, parser.parse("ขอเมนูมังสวิรัติ", List.of()), List.of(), m -> 0).notices()).contains(veg);
        assertThat(pb.build(few, parser.parse("ขอผัดผัก", List.of()), List.of(), m -> 0).notices()).doesNotContain(jay, veg);
        Conditions real = new ConditionParser(props, index.vocabulary()).parse("ขอเมนูมังสวิรัติ", List.of());
        assertThat(pb.build(index.menus().values(), real, List.of(), m -> 0).notices()).doesNotContain(veg);
        // ทุกคำตอบที่มี diet: แจ้งเรื่องผงปรุงรส/น้ำซุป; ไม่มี diet ไม่แจ้ง
        assertThat(pb.build(index.menus().values(), real, List.of(), m -> 0).notices()).contains(props.dietDataNotice());
        assertThat(pb.build(few, parser.parse("ขออาหารเจ", List.of()), List.of(), m -> 0).notices()).contains(props.dietDataNotice());
        assertThat(pb.build(few, parser.parse("ขอผัดผัก", List.of()), List.of(), m -> 0).notices()).doesNotContain(props.dietDataNotice());
    }
}
