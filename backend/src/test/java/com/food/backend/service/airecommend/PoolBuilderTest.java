package com.food.backend.service.airecommend;

import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** คัดกลุ่มเมนู: ข้อห้ามเด็ดขาด + ใกล้เคียงพอ + ผ่อนเงื่อนไข */
class PoolBuilderTest {

    private static final PoolBuilder POOL = new PoolBuilder(ConditionParserTest.PROPS);

    private static Menu menu(String name, List<String> tags, List<String> foodIngs, List<String> seasonings) {
        List<String> all = new ArrayList<>(foodIngs);
        all.addAll(seasonings);
        String text = (name + " " + String.join(" ", all) + " " + String.join(" ", tags)).toLowerCase();
        String food = (name + " " + String.join(" ", foodIngs) + " " + String.join(" ", tags)).toLowerCase();
        return new Menu(UUID.nameUUIDFromBytes(name.getBytes()), name, name, "https://x/" + name.hashCode(),
                new LinkedHashSet<>(tags), List.of(), all, text, food);
    }

    private static final List<Menu> MENUS = List.of(
            menu("ผัดกะเพราหมูสับ", List.of("เมนูผัดเผ็ด", "อาหารจานเดียว"), List.of("หมูสับ", "ข้าวสวย"), List.of("น้ำปลา")),
            menu("ต้มยำกุ้ง", List.of("เมนูต้ม", "เมนูกุ้ง"), List.of("กุ้ง", "เห็ดฟาง"), List.of("น้ำปลา", "พริก")),
            menu("ไก่ทอดกระเทียม", List.of("เมนูทอด", "เมนูไก่"), List.of("ไก่", "น้ำมันพืช"), List.of("กระเทียม")),
            menu("สลัดอกไก่", List.of("เมนูอาหารคลีน", "อาหารเพื่อสุขภาพ"), List.of("อกไก่", "ผักสลัด"), List.of()),
            menu("แกงจืดเต้าหู้", List.of("แกงจืด", "เมนูกับข้าว"), List.of("เต้าหู้", "หมูสับ"), List.of("ซีอิ๊วขาว")),
            menu("ปลาทอดน้ำปลา", List.of("เมนูทอด", "เมนูปลา"), List.of("ปลา", "น้ำมันพืช"), List.of("น้ำปลา")),
            menu("ไข่เจียว", List.of("เมนูไข่", "เมนูทอด"), List.of("ไข่ไก่"), List.of("น้ำปลา")));

    private static Conditions c(String text) {
        return ConditionParserTest.P.parse(text, List.of());
    }

    private static Set<String> names(PoolBuilder.Pool p) {
        Set<String> out = new HashSet<>();
        p.ids().forEach(id -> MENUS.stream().filter(m -> m.id().equals(id)).findFirst().ifPresent(m -> out.add(m.menuName())));
        return out;
    }

    @Test
    void exclusionsAreAbsoluteAndPoolIsCloseEnough() {
        var pool = POOL.build(MENUS, c("ของทอด ไม่กินหมู"), List.of(), m -> 0);
        assertThat(names(pool)).containsExactlyInAnyOrder("ไก่ทอดกระเทียม", "ปลาทอดน้ำปลา", "ไข่เจียว");
        var noPork = POOL.build(MENUS, c("ไม่กินหมู"), List.of(), m -> 0);   // ไม่มีเงื่อนไขบวก → ทุกเมนูที่ผ่านข้อห้าม
        assertThat(names(noPork)).doesNotContain("ผัดกะเพราหมูสับ", "แกงจืดเต้าหู้").hasSize(5);
    }

    @Test
    void seasoningOnlyDoesNotTriggerFoodExclusionButAllergyDoes() {
        // "ไม่กินปลา" ไม่ตัดเมนูที่มีแค่น้ำปลา
        var noFish = POOL.build(MENUS, c("ไม่กินปลา"), List.of(), m -> 0);
        assertThat(names(noFish)).doesNotContain("ปลาทอดน้ำปลา").contains("ไข่เจียว", "ต้มยำกุ้ง");
        // "ไม่ใส่น้ำปลา" ตัด
        var noSauce = POOL.build(MENUS, c("ไม่ใส่น้ำปลา"), List.of(), m -> 0);
        assertThat(names(noSauce)).containsExactlyInAnyOrder("ไก่ทอดกระเทียม", "สลัดอกไก่", "แกงจืดเต้าหู้");
        // แพ้ปลา (โปรไฟล์) → ตัดทุกเมนูที่มีปลา รวมเครื่องปรุง
        var allergy = POOL.build(MENUS, c("แนะนำอะไรก็ได้"), List.of("ปลา"), m -> 0);
        assertThat(names(allergy)).containsExactlyInAnyOrder("ไก่ทอดกระเทียม", "สลัดอกไก่", "แกงจืดเต้าหู้");
        var shrimp = POOL.build(MENUS, c("อาหารเผ็ด"), List.of("กุ้ง"), m -> 0);
        assertThat(names(shrimp)).doesNotContain("ต้มยำกุ้ง");
    }

    @Test
    void notSpicyExcludesSpicyTags() {
        var pool = POOL.build(MENUS, c("ไม่เผ็ด"), List.of(), m -> 0);
        assertThat(names(pool)).doesNotContain("ผัดกะเพราหมูสับ");
    }

    @Test
    void relaxesNonForbiddenConditionsButNeverExclusions() {
        // มื้อเช้าไม่มี tag ตรง แต่ "ทอด" มี → ผ่อนมื้อพร้อม notice
        var pool = POOL.build(MENUS, c("ของทอดมื้อดึก ไม่กินไก่"), List.of(), m -> 0);
        assertThat(names(pool)).containsExactly("ปลาทอดน้ำปลา");   // ไข่เจียวมี "ไข่ไก่" → ตัด (ไก่)
        var none = POOL.build(MENUS, c("อยากกินแซลมอน"), List.of(), m -> 0);
        assertThat(none.ids()).isEmpty();
    }

    // ---------------- ระดับความตรง + ประเภทเมนู ----------------

    private static Menu dish(String name, List<String> tags, List<String> ingredients) {
        String text = (name + " " + String.join(" ", ingredients) + " " + String.join(" ", tags)).toLowerCase();
        return new Menu(UUID.nameUUIDFromBytes(name.getBytes()), name + " สูตรอร่อย", name, "https://x/" + name.hashCode(),
                new LinkedHashSet<>(tags), List.of(), ingredients, text, text);
    }

    private static Set<String> names(PoolBuilder.Pool p, List<Menu> menus) {
        Set<String> out = new HashSet<>();
        p.ids().forEach(id -> menus.stream().filter(m -> m.id().equals(id)).findFirst().ifPresent(m -> out.add(m.shortName())));
        return out;
    }

    private static final Menu PUMPKIN_CURRY = dish("แกงฟักทองไก่", List.of("เมนูแกง"), List.of("ฟักทอง", "ไก่", "พริกแกง"));
    private static final Menu PUMPKIN_CUSTARD = dish("สังขยาฟักทอง", List.of("เมนูของหวาน"), List.of("ไข่ไก่", "น้ำตาล", "ผลฟักทอง"));
    private static final Menu BUAD = dish("ฟักทองแกงบวด", List.of("เมนูของหวาน"), List.of("ฟักทอง", "กะทิ"));
    private static final Menu SOUP = dish("ซุปครีม", List.of("เมนูซุป"), List.of("ฟักทองญี่ปุ่น", "นม", "เนย"));
    private static final Menu LIANG = dish("แกงเลียงกุ้ง", List.of("เมนูแกง"), List.of("กุ้ง", "ตำลึง", "บวบ", "ข้าวโพด", "ฟักทอง"));
    private static final Menu BUALOY = dish("บัวลอยไข่หวาน", List.of("เมนูของหวาน"), List.of("แป้งข้าวเหนียว", "น้ำ", "ฟักทอง", "กะทิ"));
    private static final Menu COOKIE = dish("คุกกี้ธัญพืช", List.of("เมนูของหวาน"), List.of("ข้าวโอ๊ต", "เมล็ดฟักทอง"));
    private static final Menu GRANOLA = dish("ขนมธัญพืชอบ", List.of("อาหารว่าง"), List.of("ข้าวโอ๊ต", "น้ำผึ้ง", "เมล็ดฟักทอง"));

    @Test
    void strongMatchesOnlyWhenThereAreEnough() {
        List<Menu> menus = List.of(PUMPKIN_CURRY, PUMPKIN_CUSTARD, BUAD, SOUP, LIANG, BUALOY, COOKIE, GRANOLA);
        var pool = POOL.build(menus, c("อยากกินฟักทอง"), List.of(), m -> 0);
        // ชื่อ / วัตถุดิบหลัก (ลำดับ 1-2) = ตรงมาก; ตำแหน่งท้ายๆ = ตรงน้อย (ไม่เอาเมื่อมีตรงมากพอ); เมล็ดฟักทอง = ไม่นับ
        assertThat(names(pool, menus)).containsExactlyInAnyOrder("แกงฟักทองไก่", "สังขยาฟักทอง", "ฟักทองแกงบวด", "ซุปครีม");
        assertThat(pool.strongOnly()).isTrue();
        assertThat(POOL.includeLevel(PUMPKIN_CUSTARD, "ฟักทอง")).isEqualTo(PoolBuilder.Level.STRONG);   // ชื่อ
        assertThat(POOL.includeLevel(LIANG, "ฟักทอง")).isEqualTo(PoolBuilder.Level.MINOR);
        assertThat(POOL.includeLevel(GRANOLA, "ฟักทอง")).isEqualTo(PoolBuilder.Level.NONE);

        // ตรงมากไม่ถึง 3 ชื่อ → รวมกลุ่มตรงน้อยด้วย (ตรงมากได้คะแนนสูงกว่า แต่ไม่ตัดตรงน้อยทิ้ง)
        List<Menu> few = List.of(PUMPKIN_CURRY, BUAD, LIANG, BUALOY, COOKIE);
        var mixed = POOL.build(few, c("อยากกินฟักทอง"), List.of(), m -> 0);
        assertThat(names(mixed, few)).containsExactlyInAnyOrder("แกงฟักทองไก่", "ฟักทองแกงบวด", "แกงเลียงกุ้ง", "บัวลอยไข่หวาน");
        assertThat(mixed.strongOnly()).isFalse();
    }

    @Test
    void compoundIngredientWordsDoNotCount() {
        Menu oil = dish("ไข่เจียวสมุนไพร", List.of("เมนูไข่"), List.of("น้ำมันมะพร้าว", "ไข่ไก่"));
        Menu coconut = dish("ขนมมะพร้าวอ่อน", List.of("เมนูของหวาน"), List.of("เนื้อมะพร้าวอ่อน", "แป้ง"));
        Menu fishSauce = dish("ผัดผักบุ้ง", List.of("เมนูผัด"), List.of("น้ำปลา", "ผักบุ้ง"));
        assertThat(POOL.includeLevel(oil, "มะพร้าว")).isEqualTo(PoolBuilder.Level.NONE);
        assertThat(POOL.includeLevel(coconut, "มะพร้าว")).isEqualTo(PoolBuilder.Level.STRONG);
        assertThat(POOL.includeLevel(fishSauce, "ปลา")).isEqualTo(PoolBuilder.Level.NONE);
        assertThat(POOL.includeLevel(dish("แกงส้มปลา", List.of(), List.of("ปลาช่อน")), "ปลา")).isEqualTo(PoolBuilder.Level.STRONG);
    }

    @Test
    void nonMealCategoriesAreExcludedUnlessAsked() {
        Menu soy = dish("น้ำเต้าหู้", List.of(), List.of("ถั่วเหลือง"));
        Menu smoothie = dish("อะโวคาโดปั่น", List.of("เมนูเครื่องดื่ม", "เมนูปั่น"), List.of("อะโวคาโด", "นม"));
        Menu cosmo = dish("คอสโมโพลิแทน", List.of("เมนูเครื่องดื่ม", "เมนูค็อกเทล"), List.of("วอดก้า"));
        Menu cosmoTitled = new Menu(UUID.randomUUID(), "B-52 ค็อกเทล เลเยอร์สวย", "B-52", "https://x/b52",
                Set.of("เมนูเครื่องดื่ม"), List.of(), List.of("เหล้า"), "b-52", "b-52");
        Menu dip = dish("น้ำจิ้มซีฟู้ด", List.of("เมนูทำขาย"), List.of("พริก", "มะนาว"));
        Menu peanut = dish("เนยถั่ว", List.of("อาหารเพื่อสุขภาพ"), List.of("ถั่วลิสง"));
        Menu mango = dish("มะม่วงอบแห้ง", List.of("เมนูของหวาน", "อาหารว่าง"), List.of("มะม่วง", "น้ำตาล"));
        Menu cracker = dish("ข้าวเกรียบกุ้ง", List.of("ของกินเล่น"), List.of("กุ้ง", "แป้งมัน"));
        Menu steamed = dish("ข้าวเกรียบปากหม้อ", List.of("อาหารว่าง", "ขนมนึ่ง"), List.of("แป้งข้าวเจ้า", "หมูสับ"));
        Menu cookie = dish("คุกกี้เนย", List.of("เมนูของหวาน", "เมนูคุกกี้"), List.of("แป้ง", "เนย"));
        Menu dessert = dish("ฟักทองแกงบวด", List.of("เมนูของหวาน"), List.of("ฟักทอง", "กะทิ"));
        Menu stirFry = dish("ผัดกะเพราไก่", List.of("เมนูผัด"), List.of("ไก่", "กะเพรา"));
        Menu grassJelly = dish("เฉาก๊วยนมสด", List.of("เมนูของหวาน", "เมนูเครื่องดื่ม"), List.of("เฉาก๊วย", "นมสด"));
        List<Menu> menus = List.of(soy, smoothie, cosmo, cosmoTitled, dip, peanut, mango, cracker, steamed, cookie, dessert, stirFry,
                grassJelly);

        assertThat(POOL.categoriesOf(cosmoTitled)).containsExactlyInAnyOrder("drink", "cocktail");
        assertThat(POOL.categoriesOf(steamed)).isEmpty();
        assertThat(names(POOL.build(menus, c("แนะนำอะไรก็ได้"), List.of(), m -> 0), menus))
                .containsExactlyInAnyOrder("ข้าวเกรียบปากหม้อ", "ฟักทองแกงบวด", "ผัดกะเพราไก่");
        assertThat(names(POOL.build(menus, c("ขอเครื่องดื่ม"), List.of(), m -> 0), menus))
                .containsExactlyInAnyOrder("น้ำเต้าหู้", "อะโวคาโดปั่น", "เฉาก๊วยนมสด");   // ค็อกเทลยังไม่ปลดล็อก
        assertThat(names(POOL.build(menus, c("ขอค็อกเทล"), List.of(), m -> 0), menus))
                .containsExactlyInAnyOrder("คอสโมโพลิแทน", "B-52");
        assertThat(names(POOL.build(menus, c("ขอของหวาน"), List.of(), m -> 0), menus))
                .contains("มะม่วงอบแห้ง", "คุกกี้เนย", "ฟักทองแกงบวด", "เฉาก๊วยนมสด")   // ของหวานที่ติด tag เครื่องดื่ม
                .doesNotContain("เนยถั่ว", "น้ำเต้าหู้", "อะโวคาโดปั่น");
        assertThat(POOL.categoriesOf(grassJelly)).containsExactlyInAnyOrder("drink", "drink_dessert");
        assertThat(names(POOL.build(menus, c("ขอน้ำจิ้ม"), List.of(), m -> 0), menus)).containsExactly("น้ำจิ้มซีฟู้ด");
        assertThat(names(POOL.build(menus, c("ขอแยมหรือเนยถั่ว"), List.of(), m -> 0), menus)).containsExactly("เนยถั่ว");
        // "อยากกินกุ้ง" ไม่ได้ปลดล็อกขนมขบเคี้ยว
        assertThat(names(POOL.build(menus, c("อยากกินกุ้ง"), List.of(), m -> 0), menus)).doesNotContain("ข้าวเกรียบกุ้ง");
    }

    @Test
    void strictMealKeepsOnlyThatMealAndNeverRelaxesIt() {
        Menu omelet = dish("ไข่เจียวหมูสับ", List.of("เมนูไข่", "เมนูอาหารเช้า"), List.of("ไข่ไก่", "หมูสับ"));
        Menu curry = dish("แกงเขียวหวานไก่", List.of("เมนูแกง", "เมนูกับข้าว"), List.of("ไก่", "พริกแกง"));
        Menu noodle = dish("ผัดซีอิ๊ว", List.of("เมนูเส้น", "อาหารจานเดียว"), List.of("เส้นใหญ่", "หมู"));
        List<Menu> menus = List.of(omelet, curry, noodle);
        Conditions all = c("ขอเมนูทั้งวัน");
        assertThat(names(POOL.build(menus, all.forMeal("dinner"), List.of(), m -> 0, true), menus)).containsExactly("แกงเขียวหวานไก่");
        // ไม่มีเมนูมื้อเช้าที่ไม่มีหมู → ว่าง (ไม่ผ่อนมื้อ ไม่เติมเมนูมื้ออื่น)
        Conditions noPork = c("ไม่เอาหมู ขอเมนูเช้ากับเย็น");
        assertThat(POOL.build(menus, noPork.forMeal("breakfast"), List.of(), m -> 0, true).ids()).isEmpty();
        // แบบเดิม (ไม่บังคับ) ผ่อนมื้อแล้วได้เมนูอื่น — พฤติกรรมมื้อเดียวไม่เปลี่ยน
        assertThat(POOL.build(menus, noPork.forMeal("breakfast"), List.of(), m -> 0).ids()).isNotEmpty();
        // เงื่อนไขบวกอื่น (เผ็ด) ยังเป็น "ใกล้เคียงพอ" แบบเดิม — แต่ทุกเมนูต้องเป็นมื้อกลางวัน (ไม่ข้ามไปมื้ออื่น)
        assertThat(names(POOL.build(menus, c("ขอเมนูเผ็ด เที่ยงกับเย็น").forMeal("lunch"), List.of(), m -> 0, true), menus))
                .containsExactly("ผัดซีอิ๊ว");
    }
}
