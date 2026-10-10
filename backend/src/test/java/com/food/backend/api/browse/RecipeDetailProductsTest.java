package com.food.backend.api.browse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** GET /api/recipes/{id} — ingredients[].products (อ่าน DB จริงอย่างเดียว ไม่เขียนข้อมูล) */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class RecipeDetailProductsTest {

    private static final List<String> OLD_FIELDS = List.of(
            "ingredientId", "name", "quantity", "unit", "quantityText", "position", "imageUrl", "linkUrl");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    /** เมนูที่มีวัตถุดิบซึ่งมีสินค้าครบ 2 ร้าน และบางร้านจับคู่ได้หลายชิ้น (ต้องเลือกถูกสุด) */
    private String pickMenu() {
        return jdbc.queryForObject("""
                SELECT ri.menu_id::text FROM recipe_ingredient ri
                JOIN (SELECT ingredient_id FROM product
                      WHERE image_url ~* '^https?://' AND source_url ~* '^https?://'
                      GROUP BY ingredient_id
                      HAVING count(DISTINCT lower(source)) = 2 AND count(*) > 2) p ON p.ingredient_id = ri.ingredient_id
                GROUP BY ri.menu_id ORDER BY count(*) DESC, ri.menu_id LIMIT 1""", String.class);
    }

    private JsonNode detail(String id) throws Exception {
        return json.readTree(mvc.perform(get("/api/recipes/" + id)).andReturn().getResponse().getContentAsString());
    }

    @Test
    void products_onePerStore_cheapest_bigcFirst_httpOnly_oldFieldsKept() throws Exception {
        JsonNode ings = detail(pickMenu()).get("ingredients");
        assertThat(ings.size()).isPositive();
        int twoStores = 0;
        for (JsonNode ing : ings) {
            String ingId = ing.get("ingredientId").asText();
            List<String> keys = new ArrayList<>();
            ing.fieldNames().forEachRemaining(keys::add);
            assertThat(keys).containsSubsequence(OLD_FIELDS).endsWith("products");

            // ลิงก์ของการ์ดเดิม = logic เดิม (ถูกสุดรวมทุกร้าน)
            List<Map<String, Object>> media = jdbc.queryForList("""
                    SELECT source_url FROM product WHERE ingredient_id = ?::uuid
                      AND image_url IS NOT NULL AND image_url <> '' AND source_url ~* '^https?://'
                    ORDER BY price ASC NULLS LAST, product_id LIMIT 1""", ingId);
            assertThat(ing.get("linkUrl").isNull() ? null : ing.get("linkUrl").asText())
                    .isEqualTo(media.isEmpty() ? null : media.get(0).get("source_url"));

            List<String> stores = new ArrayList<>();
            for (JsonNode p : ing.get("products")) {
                String store = p.get("store").asText();
                stores.add(store);
                assertThat(p.get("url").asText()).matches("(?i)^https?://.*");
                assertThat(p.get("imageUrl").asText()).matches("(?i)^https?://.*");
                BigDecimal min = jdbc.queryForObject("""
                        SELECT min(price) FROM product WHERE ingredient_id = ?::uuid AND lower(source) LIKE ?
                          AND image_url ~* '^https?://' AND source_url ~* '^https?://'""", BigDecimal.class,
                        ingId, store.equals("BIGC") ? "bigc%" : "lotus%");
                if (min != null) {
                    assertThat(p.get("price").decimalValue()).isEqualByComparingTo(min);
                }
            }
            assertThat(stores).doesNotHaveDuplicates().isSubsetOf("BIGC", "LOTUS");
            if (stores.size() == 2) {
                assertThat(stores).containsExactly("BIGC", "LOTUS");
                twoStores++;
            }
        }
        assertThat(twoStores).isPositive();
    }

    /** GET /api/recipes (list ที่หน้าแรกใช้): ชื่อสั้น displayName + calories null (ยังไม่มีข้อมูล — ห้ามเป็น 0) */
    @Test
    void list_hasShortDisplayName_andNullCalories() throws Exception {
        JsonNode content = json.readTree(mvc.perform(get("/api/recipes").param("size", "10"))
                .andReturn().getResponse().getContentAsString()).get("content");
        assertThat(content.size()).isPositive();
        for (JsonNode r : content) {
            assertThat(r.get("menuName").asText()).isNotBlank();
            assertThat(r.get("displayName").asText()).isNotBlank().doesNotStartWith("วิธีทำ");
            assertThat(r.get("displayName").asText().length()).isLessThanOrEqualTo(r.get("menuName").asText().length());
            assertThat(r.has("calories") && r.get("calories").isNull()).isTrue();
        }
    }

    @Test
    void ingredientWithoutProducts_hasEmptyList() throws Exception {
        String menu = jdbc.queryForObject("""
                SELECT ri.menu_id::text FROM recipe_ingredient ri
                WHERE NOT EXISTS (SELECT 1 FROM product p WHERE p.ingredient_id = ri.ingredient_id)
                ORDER BY ri.menu_id LIMIT 1""", String.class);
        boolean seenEmpty = false;
        for (JsonNode ing : detail(menu).get("ingredients")) {
            assertThat(ing.get("products").isArray()).isTrue();
            seenEmpty |= ing.get("products").isEmpty();
        }
        assertThat(seenEmpty).isTrue();
    }
}
