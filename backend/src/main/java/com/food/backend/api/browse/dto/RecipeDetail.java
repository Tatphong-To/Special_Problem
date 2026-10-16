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
 * @param allergyMatches login และเมนูมีอาหารที่ผู้ใช้แพ้ → วัตถุดิบ/คำที่ตรง (เรียงตามสูตร); ไม่ login/ไม่ตรง → null
 * @param imageCredit เครดิตรูปของเรา (เว็บรูปฟรี) — ไม่มีรูปของเรา/ข้อมูลไม่ครบ → null
 * imageUrl = รูปของเราบน Cloudinary ขนาดรูปหลัก (RecipeImage.detail) — ยังไม่มี → null; sourceUrl = บทความสูตรต้นทาง (aroifin.com)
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
        Nutrition nutrition,
        List<String> allergyMatches,
        ImageCredit imageCredit
) {
    /**
     * รูปจากเว็บ: "ภาพโดย {photographer} จาก {site} ({license})" หรือ "ภาพจาก {site} ({license})" เมื่อไม่มีชื่อ,
     * ลิงก์ไป url (หน้ารูป), ai = false; license = null สำหรับ Pexels/Unsplash/Pixabay (ใบอนุญาตของเว็บเอง).
     * รูปสร้างด้วย AI: "ภาพสร้างด้วย AI ({site})" — site = ชื่อเครื่องมือ, photographer/url/license = null, ai = true.
     * style = "designed-by" (Magnific/Freepik — ข้อความตามที่ใบอนุญาตกำหนด): "designed by {photographer} - {site}",
     * site = โดเมน เช่น Magnific.com, url = หน้าแรกของเว็บ; แบบอื่น style = null.
     * licenseUrl = หน้าใบอนุญาตบน creativecommons.org ของ CC BY / CC BY-SA ตามเวอร์ชันที่กรอก (เช่น CC BY-SA 4.0 →
     * https://creativecommons.org/licenses/by-sa/4.0/) — CC0 / Public Domain / ไม่มีเวอร์ชัน → null
     */
    public record ImageCredit(String site, String photographer, String url, boolean ai, String license, String style,
                              String licenseUrl) {
    }

    /**
     * @param imageUrl รูปจากสินค้าที่จับคู่ได้ (Lotus/Big C) — ไม่มี → null
     * @param linkUrl  ลิงก์สินค้า http/https เท่านั้น — ไม่มี/ไม่ปลอดภัย → null
     * @param products สินค้าเปรียบเทียบ ร้านละไม่เกิน 1 (ถูกสุดที่มีรูป+ลิงก์), เรียง BIGC ก่อน LOTUS — ไม่มี → []
     */
    public record Ingredient(
            UUID ingredientId,
            String name,
            BigDecimal quantity,
            String unit,
            String quantityText,
            Integer position,
            String imageUrl,
            String linkUrl,
            List<ProductOffer> products
    ) {
    }

    /**
     * @param store       BIGC | LOTUS
     * @param name        ชื่อสินค้า (ตัดขนาดท้ายชื่อออกไปไว้ที่ size)
     * @param size        ขนาด/น้ำหนักที่อ่านจากท้ายชื่อ เช่น "500 กรัม" — อ่านไม่ได้ → null
     * @param unit        หน่วยขาย — ข้อมูลต้นทางไม่มีแยก; อ่านจากท้ายชื่อ "…กก.ละ" / "…แพ็คละ" → "กก." / "แพ็ค" นอกนั้น null
     * @param price       ไม่มี → null
     * @param collectedAt วันที่เก็บข้อมูล (product.scraped_at) — ไม่มี → null
     */
    public record ProductOffer(
            String store,
            String name,
            String size,
            String unit,
            BigDecimal price,
            String imageUrl,
            String url,
            java.time.LocalDate collectedAt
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
