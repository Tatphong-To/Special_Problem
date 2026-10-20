package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.util.List;

/**
 * `app.non-meal.*` — เมนูที่ไม่ใช่มื้ออาหาร (ของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว) ซ่อนจากการแนะนำทุกจุด.
 *
 * @param exclude            สวิตช์เดียว: ซ่อนจากสุ่ม/แบนเนอร์/แชต AI/เมนูแนะนำ/หน้าแรก + ซ่อนตัวเลือกใน hidden-preferences
 *                           (ค้นหาเพิ่มมื้อ, หน้า /menu/:id, ประวัติ และการคิดคะแนนไม่เปลี่ยน)
 * @param idsFile            รายการ menu_id บรรทัดละ 1 id (# = comment) — สร้างด้วย scraper.processing.profiling.non_meal_recipes
 * @param hiddenPreferences  key ของตัวเลือกใน pop-up ความชอบที่ซ่อน (ค่าที่ผู้ใช้เคยบันทึกยังอยู่แต่ไม่มีผล)
 */
@ConfigurationProperties(prefix = "app.non-meal")
public record NonMealProperties(boolean exclude, Resource idsFile, List<String> hiddenPreferences) {
    public NonMealProperties {
        hiddenPreferences = hiddenPreferences == null ? List.of() : List.copyOf(hiddenPreferences);
    }
}
