package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * `app.recipe-display.*` — การแสดงผลเมนู (การ์ดผลสุ่ม + หน้ารายละเอียด).
 *
 * @param highlights   ป้ายสั้นๆ เรียงตามลำดับความสำคัญ — เมนูได้ป้ายที่ tag ตรง สูงสุด {@code maxChips} ป้าย
 *                     (รวมป้ายแคลอรี่ถ้ามี). ยังไม่มีข้อมูลโภชนาการรายเมนู จึงอิงจาก tag ล้วน
 * @param maxChips     จำนวนป้ายสูงสุดต่อเมนู (แคลอรี่ + highlights)
 * @param namePrefixes คำนำหน้าที่ตัดออกจากชื่อบทความก่อนทำชื่อสั้น เช่น "วิธีทำ"
 * @param descriptionPrefixes คำนำหน้าที่ตัดออกจากต้นคำอธิบายตอนแสดงผล
 */
@ConfigurationProperties(prefix = "app.recipe-display")
public record RecipeDisplayProperties(
        List<Highlight> highlights,
        int maxChips,
        List<String> namePrefixes,
        List<String> descriptionPrefixes
) {
    /** icon = ชื่อไอคอนที่ frontend รู้จัก (heart, protein, clock, plate, leaf) */
    public record Highlight(String label, String icon, List<String> tags) {
    }
}
