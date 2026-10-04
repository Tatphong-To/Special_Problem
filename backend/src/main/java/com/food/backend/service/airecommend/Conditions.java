package com.food.backend.service.airecommend;

import java.util.List;
import java.util.Set;

/**
 * เงื่อนไขที่ rule-based แปลงจากข้อความ (ไม่มีข้อความดิบของผู้ใช้ — มีแค่ key/คำจาก vocabulary).
 *
 * @param preferenceKeys        key ความชอบ (spicy, clean, ...) ที่อยากได้
 * @param includeKeywords       วัตถุดิบ/เมนูที่พูดถึง (คำจาก vocabulary)
 * @param excludeKeywords       วัตถุดิบ/เมนูที่ไม่เอา — ข้อห้ามเด็ดขาด
 * @param excludePreferenceKeys ความชอบที่ไม่เอา (เช่น "ไม่เผ็ด" → spicy) — ข้อห้ามเด็ดขาด
 * @param mealTime              breakfast | lunch | dinner | late | null
 * @param count                 จำนวนเมนู (1..max)
 * @param unsupported           key ของสิ่งที่ทำไม่ได้ (budget, calories, plan)
 * @param foodRelated           เจอคำเกี่ยวกับอาหารอย่างน้อย 1 คำ
 * @param notices               ข้อความแจ้งจากการแปลง (เช่น ขอเกินจำนวนสูงสุด)
 * @param categories            ประเภทเมนูที่ขอโดยตรง (drink, snack, ...) — ปลดล็อก + เป็นเงื่อนไขบวก
 * @param allowedCategories     ประเภทเมนูที่ปลดล็อก (รวม categories) — ประเภทอื่นในรายการ menu-categories ถูกตัดออก
 */
public record Conditions(Set<String> preferenceKeys, Set<String> includeKeywords, Set<String> excludeKeywords,
                         Set<String> excludePreferenceKeys, String mealTime, int count, List<String> unsupported,
                         boolean foodRelated, List<String> notices, Set<String> categories, Set<String> allowedCategories) {

    public Conditions {
        categories = categories == null ? Set.of() : categories;   // token เก่า (ก่อนมี field นี้) → ว่าง
        allowedCategories = allowedCategories == null ? Set.of() : allowedCategories;
    }

    public boolean hasPositive() {
        return !preferenceKeys.isEmpty() || !includeKeywords.isEmpty() || mealTime != null || !categories.isEmpty();
    }
}
