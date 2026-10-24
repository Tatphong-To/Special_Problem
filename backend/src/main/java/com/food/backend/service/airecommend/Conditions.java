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
 * @param mealTime              มื้อเดียวที่ขอ (breakfast | lunch | dinner | late) — null ถ้าไม่ระบุหรือขอหลายมื้อ
 * @param count                 จำนวนเมนู (1..max) — ขอหลายมื้อ = จำนวนต่อมื้อ (1..max-count-per-meal)
 * @param unsupported           key ของสิ่งที่ทำไม่ได้ (budget, calories, plan)
 * @param foodRelated           เจอคำเกี่ยวกับอาหารอย่างน้อย 1 คำ
 * @param notices               ข้อความแจ้งจากการแปลง (เช่น ขอเกินจำนวนสูงสุด)
 * @param categories            ประเภทเมนูที่ขอโดยตรง (drink, snack, ...) — ปลดล็อก + เป็นเงื่อนไขบวก
 * @param allowedCategories     ประเภทเมนูที่ปลดล็อก (รวม categories) — ประเภทอื่นในรายการ menu-categories ถูกตัดออก
 * @param meals                 มื้อที่ขอทั้งหมดตามลำดับที่พิมพ์ (ว่าง = ไม่ระบุ, 1 = เหมือน mealTime, >= 2 = แนะนำแยกต่อมื้อ)
 * @param allergenKeys          อาหารที่แพ้ที่พิมพ์ในแชต ("แพ้กุ้ง" → shrimp, key ของ allergens.yml) — ตัดเมนูด้วยกฎเดียวกับโปรไฟล์
 *                              (รวมวัตถุดิบแฝง) เป็นข้อห้ามเด็ดขาด สะสมตลอดบทสนทนา
 * @param diets                 อาหารตามหลักการกินที่ขอ (vegetarian | jay — ai-recommend-rules.yml diets) — ข้อห้ามเด็ดขาด สะสมตลอดบทสนทนา
 * @param subtypes              ประเภทย่อยของความชอบที่ขอ ("แกง" → curry ใน soup_curry — preference-subtypes) — คัดจากประเภทย่อยก่อน
 */
public record Conditions(Set<String> preferenceKeys, Set<String> includeKeywords, Set<String> excludeKeywords,
                         Set<String> excludePreferenceKeys, String mealTime, int count, List<String> unsupported,
                         boolean foodRelated, List<String> notices, Set<String> categories, Set<String> allowedCategories,
                         List<String> meals, Set<String> allergenKeys, Set<String> diets, Set<String> subtypes) {

    public Conditions {
        categories = categories == null ? Set.of() : categories;   // token เก่า (ก่อนมี field นี้) → ว่าง
        allowedCategories = allowedCategories == null ? Set.of() : allowedCategories;
        allergenKeys = allergenKeys == null ? Set.of() : Set.copyOf(allergenKeys);   // token เก่า → ว่าง
        diets = diets == null ? Set.of() : Set.copyOf(diets);
        subtypes = subtypes == null ? Set.of() : Set.copyOf(subtypes);   // token เก่า → ว่าง
        // meals กับ mealTime ต้องตรงกันเสมอ: token เก่ามีแต่ mealTime; มื้อเดียว → mealTime = มื้อนั้น; หลายมื้อ → mealTime = null
        if (meals == null || meals.isEmpty()) meals = mealTime == null ? List.of() : List.of(mealTime);
        else meals = List.copyOf(meals);
        mealTime = meals.size() == 1 ? meals.get(0) : null;
    }

    public boolean hasPositive() {
        return !preferenceKeys.isEmpty() || !includeKeywords.isEmpty() || !meals.isEmpty() || !categories.isEmpty();
    }

    /** ขอหลายมื้อในข้อความเดียว → แนะนำแยกต่อมื้อ */
    public boolean multiMeal() {
        return meals.size() > 1;
    }

    /** ขอเมนูแบบกว้าง 1 เมนู (ข้อความที่กฎแปลงไม่ได้ เช่นภาษาอังกฤษ) + ข้อความแจ้ง */
    public Conditions broadFoodRequest(String notice) {
        List<String> n = new java.util.ArrayList<>(notices);
        if (notice != null && !notice.isBlank()) n.add(notice);
        return new Conditions(preferenceKeys, includeKeywords, excludeKeywords, excludePreferenceKeys, mealTime, 1, unsupported,
                true, List.copyOf(n), categories, allowedCategories, meals, allergenKeys, diets, subtypes);
    }

    /** เงื่อนไขเดียวกันแต่เหลือมื้อเดียว (ใช้คัดเมนูของมื้อนั้นในคำขอหลายมื้อ / "ขอเมนูอื่น" ของมื้อนั้น) */
    public Conditions forMeal(String meal) {
        return new Conditions(preferenceKeys, includeKeywords, excludeKeywords, excludePreferenceKeys, meal, count, unsupported,
                foodRelated, notices, categories, allowedCategories, List.of(meal), allergenKeys, diets, subtypes);
    }
}
