package com.food.backend.api.browse;

import java.util.Map;
import java.util.Optional;

/**
 * 6 หมวดวัตถุดิบ (bucket) — ใช้ทั้ง (1) browse filter `GET /api/ingredients?category=MEAT` และ
 * (2) category-fallback link ตอน ingredient ไม่มี exact product match (Phase 2.4 / 5.5).
 *
 * `code` = ค่าที่เก็บใน `ingredient_master.category` (backfill Phase 3.7) และรับเป็น query param.
 * `slug` = ใช้ใน URL `/category/{slug}` (frontend Phase 7.11) และ `ingredient_resolution.fallback_category_slug`.
 * PRODUCT_CATEGORY = map ค่า `product.category` ดิบ (Lotus/BigC) → bucket (port จาก match_products.py).
 */
public enum CategoryBucket {

    MEAT("meat-seafood", "เนื้อสัตว์ & อาหารทะเล"),
    PRODUCE("vegetables-fruits", "ผัก & ผลไม้ & สมุนไพรสด"),
    DAIRY_EGG("dairy-eggs", "ไข่ & ผลิตภัณฑ์นม"),
    DRY_STAPLE("rice-flour-noodles", "ข้าว แป้ง เส้น & ของแห้ง"),
    SEASONING("seasonings-sauces", "เครื่องปรุง & ซอส"),
    OIL("cooking-oil", "น้ำมันปรุงอาหาร");

    private final String slug;
    private final String labelTh;

    CategoryBucket(String slug, String labelTh) {
        this.slug = slug;
        this.labelTh = labelTh;
    }

    public String code() {
        return name();
    }

    public String slug() {
        return slug;
    }

    public String labelTh() {
        return labelTh;
    }

    public static Optional<CategoryBucket> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(CategoryBucket.valueOf(code.trim().toUpperCase()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public static Optional<CategoryBucket> fromSlug(String slug) {
        if (slug == null) {
            return Optional.empty();
        }
        for (CategoryBucket b : values()) {
            if (b.slug.equalsIgnoreCase(slug.trim())) {
                return Optional.of(b);
            }
        }
        return Optional.empty();
    }

    /** ค่า `product.category` ดิบ → bucket. ค่าที่ไม่อยู่ที่นี่ (อาหารกระป๋อง / อาหารแปรรูป) ไม่นับเข้า 6 bucket. */
    public static final Map<String, CategoryBucket> PRODUCT_CATEGORY = Map.ofEntries(
            Map.entry("เนื้อสัตว์", MEAT),
            Map.entry("ไส้กรอก ลูกชิ้น แฮม", MEAT),
            Map.entry("ปลาและอาหารทะเล", MEAT),
            Map.entry("ผัก", PRODUCE),
            Map.entry("ผลไม้", PRODUCE),
            Map.entry("ผักและผลไม้", PRODUCE),
            Map.entry("ไข่", DAIRY_EGG),
            Map.entry("ไข่ ชีส เนยและโยเกิร์ต", DAIRY_EGG),
            Map.entry("นมสด", DAIRY_EGG),
            Map.entry("ผลิตภัณฑ์จากนม", DAIRY_EGG),
            Map.entry("ข้าว", DRY_STAPLE),
            Map.entry("ข้าว ธัญพืช สมุนไพรแห้ง", DRY_STAPLE),
            Map.entry("ของแห้ง", DRY_STAPLE),
            Map.entry("แป้ง วุ้นเส้น พาสต้า ก๋วยเตี๋ยว", DRY_STAPLE),
            Map.entry("ก๋วยเตี๋ยว พาสต้า สปาเก็ตตี้", DRY_STAPLE),
            Map.entry("ส่วนผสมเบเกอรี่ สารให้ความหวาน", DRY_STAPLE),
            Map.entry("ส่วนผสมเบเกอรี่และของหวาน", DRY_STAPLE),
            Map.entry("เครื่องปรุงรส", SEASONING),
            Map.entry("เครื่องปรุงรสและเครื่องเทศ", SEASONING),
            Map.entry("ซอสปรุงรสและทำอาหาร", SEASONING),
            Map.entry("มายองเนสและมัสตาร์ด", SEASONING),
            Map.entry("ซีเรียล สเปรด น้ำสลัด", SEASONING),
            Map.entry("น้ำมันพืช", OIL)
    );
}
