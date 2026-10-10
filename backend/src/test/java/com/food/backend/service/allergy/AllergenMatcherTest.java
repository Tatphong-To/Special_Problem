package com.food.backend.service.allergy;

import com.food.backend.config.AllergenProperties;
import com.food.backend.service.recipe.RecipePresentation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** กฎใน allergens.yml จริง + ข้อมูลเมนูจริง (อ่าน DB อย่างเดียว) */
@SpringBootTest
class AllergenMatcherTest {

    @Autowired AllergenMatcher matcher;
    @Autowired AllergenProperties props;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecipePresentation presentation;

    private static Allergies keys(String... k) {
        return new Allergies(List.of(k), List.of());
    }

    @Test
    void keysIncludeHiddenIngredients_andExceptionsAreNotMatched() {
        assertThat(matcher.matches(null, List.of("กะปิ", "น้ำพริกเผา", "ข้าว"), keys("shrimp"))).containsExactly("กะปิ", "น้ำพริกเผา");
        assertThat(matcher.matches(null, List.of("น้ำปลา", "ปลาร้า", "ปลาหมึก", "ปลายข้าวหอมมะลิใหม่", "ปีกปลายไก่"), keys("fish")))
                .containsExactly("น้ำปลา", "ปลาร้า");
        assertThat(matcher.matches(null, List.of("ซอสหอยนางรม", "ปลาหมึก"), keys("shellfish"))).containsExactly("ซอสหอยนางรม", "ปลาหมึก");
        assertThat(matcher.matches(null, List.of("ซีอิ๊วขาว", "เต้าเจี้ยว", "เต้าหู้ขาว", "น้ำมันถั่วเหลือง"), keys("soy")))
                .containsExactly("ซีอิ๊วขาว", "เต้าเจี้ยว", "เต้าหู้ขาว");
        assertThat(matcher.matches(null, List.of("เนยสด", "ชีส", "วิปปิ้งครีม", "นม", "ขนมปัง", "แหนมหมู", "น้ำมันมะกอก", "นมถั่วเหลือง"),
                keys("milk"))).containsExactly("เนยสด", "ชีส", "วิปปิ้งครีม", "นม");
        assertThat(matcher.matches(null, List.of("น้ำปูนใส", "ปูม้า"), keys("crab"))).containsExactly("ปูม้า");
        assertThat(matcher.matches(null, List.of("ไข่มุก", "ไข่ไก่", "บะหมี่ไข่"), keys("egg"))).containsExactly("ไข่ไก่", "บะหมี่ไข่");
        assertThat(matcher.matches(null, List.of("แป้งสาลีอเนกประสงค์", "แป้งปอเปี๊ยะเวียดนาม แพ็ก", "เส้นหมี่ขาว"), keys("wheat")))
                .containsExactly("แป้งสาลีอเนกประสงค์");
        assertThat(matcher.matches(null, List.of("น้ำมันงา", "ถั่วงอก"), keys("sesame"))).containsExactly("น้ำมันงา");
        assertThat(matcher.matches(null, List.of("ถั่วลิสงคั่ว", "ถั่วเขียว"), keys("peanut"))).containsExactly("ถั่วลิสงคั่ว");
    }

    @Test
    void customWords_matchIngredientsAndShortName() {
        Allergies a = new Allergies(List.of(), List.of("ผักชี"));
        assertThat(matcher.matches("ยำผักชี", List.of("ผักชีซอย", "พริก"), a)).containsExactly("ผักชีซอย");
        // ตรงแค่ชื่อเมนู (วัตถุดิบไม่มีคำนั้น) → คืนคำ
        assertThat(matcher.matches("ข้าวผัดผักชี", List.of("ข้าว"), a)).containsExactly("ผักชี");
        assertThat(matcher.matches("ต้มจืด", List.of("หมูสับ"), a)).isEmpty();
    }

    @Test
    void causes_areLabelsOrCustomWordsThatBlockTheMenu() {
        Allergies a = new Allergies(List.of("shrimp", "fish", "crab"), List.of("ผักชี"));
        // กะปิ → กุ้ง (label), น้ำปลา → ปลา, ผักชีจากชื่อเมนู; ปู ไม่ตรง (น้ำปูนใส เป็นคำยกเว้น)
        assertThat(matcher.causes("ยำผักชีกุ้ง", List.of("กะปิ", "น้ำปลา", "น้ำปูนใส"), a)).containsExactly("กุ้ง", "ปลา", "ผักชี");
        assertThat(matcher.causes("ต้มจืด", List.of("หมูสับ"), a)).isEmpty();
    }

    @Test
    void legacyArrayFormat_isRead() {
        Allergies a = Allergies.parse(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode()
                .add("shrimp").add("ผักชี"), matcher.keys());
        assertThat(a.keys()).containsExactly("shrimp");
        assertThat(a.custom()).containsExactly("ผักชี");
    }

    /** ทุก key ตัดเมนูได้อย่างน้อย 1 เมนูแต่ไม่ใช่ทั้งหมด (พิมพ์จำนวนเมนูที่ถูกตัดต่อ key ไว้ใน log) */
    @Test
    void everyKeyBlocksSomeButNotAllMenus() {
        Map<UUID, List<String>> ings = new HashMap<>();
        jdbc.query("SELECT ri.menu_id, m.name FROM recipe_ingredient ri JOIN ingredient_master m ON m.id = ri.ingredient_id",
                rs -> { ings.computeIfAbsent(rs.getObject(1, UUID.class), x -> new ArrayList<>()).add(rs.getString(2)); });
        Map<UUID, String> names = new HashMap<>();
        jdbc.query("SELECT menu_id, menu_name FROM recipe", rs -> { names.put(rs.getObject(1, UUID.class), rs.getString(2)); });
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (AllergenProperties.Item item : props.items()) {
            Allergies a = keys(item.key());
            int n = 0;
            for (var e : names.entrySet()) {
                if (matcher.blocked(presentation.shortName(e.getValue()), ings.getOrDefault(e.getKey(), List.of()), a)) n++;
            }
            counts.put(item.key(), n);
        }
        System.out.println("ALLERGEN_BLOCKED_MENUS " + names.size() + " " + counts);
        counts.forEach((k, n) -> assertThat(n).as(k).isPositive().isLessThan(names.size()));
    }
}
