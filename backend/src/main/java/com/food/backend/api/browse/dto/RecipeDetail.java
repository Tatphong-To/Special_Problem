package com.food.backend.api.browse.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.service.recipe.RecipePresentation.Chip;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * recipe เต็ม (`GET /api/recipes/{id}`) — summary + description + ingredients + steps.
 * ฟิลด์แสดงผล (หน้ารายละเอียดเมนู) เพิ่มต่อท้ายแบบไม่ทำ client เดิมพัง: ไม่มีข้อมูล = null/ว่าง (ห้ามแต่งค่า)
 *
 * @param displayName ชื่อสั้นแบบการ์ดผลสุ่ม
 * @param calories    ยังไม่มีโภชนาการรายเมนู → null
 * @param highlights  ป้ายจาก tag (logic เดียวกับการ์ดผลสุ่ม)
 * @param nutrition   ยังไม่มีข้อมูล → null
 */
public record RecipeDetail(
        UUID id,
        String menuName,
        JsonNode tags,
        String imageUrl,
        Integer servings,
        Integer prepTimeMinutes,
        Integer cookTimeMinutes,
        String source,
        String sourceUrl,
        String description,
        List<Ingredient> ingredients,
        List<Step> steps,
        String displayName,
        String calories,
        List<Chip> highlights,
        Nutrition nutrition
) {
    /**
     * @param imageUrl รูปจากสินค้าที่จับคู่ได้ (Lotus/Big C) — ไม่มี → null
     * @param linkUrl  ลิงก์สินค้า http/https เท่านั้น — ไม่มี/ไม่ปลอดภัย → null
     */
    public record Ingredient(
            UUID ingredientId,
            String name,
            BigDecimal quantity,
            String unit,
            String quantityText,
            Integer position,
            String imageUrl,
            String linkUrl
    ) {
    }

    /**
     * @param instruction ข้อความดิบจากต้นทาง (คงไว้ให้ client เดิม)
     * @param heading     หัวข้อสั้นของขั้น — ข้อมูลยังไม่มีแยก → null (ห้ามแต่ง)
     * @param text        เนื้อหาที่ตัดเลขข้อซ้ำออกแล้ว
     */
    public record Step(Integer stepNumber, String instruction, String heading, String text) {
    }

    /** กรัมต่อเสิร์ฟ — ค่าที่ไม่มีเป็น null */
    public record Nutrition(BigDecimal proteinG, BigDecimal carbohydrateG, BigDecimal fatG) {
    }
}
