package com.food.backend.domain.preference;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * ตัวเลือกใน pop-up "บอกเราหน่อย คุณชอบอาหารแบบไหน" → tag ใน recipe.tags (ข้อมูลจาก aroifin).
 *
 * <p>mapping สำรวจจาก tag จริง (2026-10-02) และเจ้าของโปรเจกต์ยืนยันแล้ว:
 * <ul>
 *   <li>รสชาติ: ยังไม่มี tag รสโดยตรง → ใช้ tag ใกล้เคียง + tag "รสเผ็ด/รสเปรี้ยว/รสหวาน/รสเค็ม" ที่จะเติมในข้อมูลภายหลัง.
 *       <b>salty ตอนนี้ยังไม่มีเมนูไหนมี tag "รสเค็ม"</b> → ไม่มีผลต่อคะแนนจนกว่าจะเติม tag</li>
 *   <li>spicy ไม่รวม "เมนูแกง" (บางแกงไม่เผ็ด)</li>
 * </ul>
 * แก้ mapping ที่ไฟล์นี้ที่เดียว (frontend ใช้แค่ key)
 */
public enum FoodPreference {

    SPICY("spicy", "รสเผ็ด", List.of(
            "เมนูผัดเผ็ด", "เมนูกะเพรา", "เมนูยำ/ตำ", "เมนูยำ", "เมนูส้มตำ", "เมนูลาบ", "เมนูน้ำพริก", "อาหารอีสาน",
            "รสเผ็ด")),
    SOUR("sour", "รสเปรี้ยว", List.of(
            "เมนูยำ/ตำ", "เมนูยำ", "เมนูส้มตำ", "เมนูหมักดอง",
            "รสเปรี้ยว")),
    SWEET("sweet", "รสหวาน", List.of(
            "เมนูของหวาน", "ขนมไทย", "เมนูเบเกอรี่", "ของหวานไทยโบราณ", "เมนูเค้ก",
            "รสหวาน")),
    SALTY("salty", "รสเค็ม", List.of(
            "รสเค็ม")),
    CLEAN("clean", "อาหารคลีน", List.of(
            "เมนูอาหารคลีน", "อาหารเพื่อสุขภาพ", "อาหารว่างเพื่อสุขภาพ", "เมนูสุขภาพ", "เมนูเพื่อสุขภาพ",
            "เมนูดีต่อสุขภาพ")),
    STIR_FRY("stir_fry", "อาหารผัด", List.of(
            "เมนูผัด", "เมนูผัดเผ็ด", "เมนูผัดหมี่")),
    FRIED("fried", "อาหารทอด", List.of(
            "เมนูทอด", "เมนูไก่ทอด")),
    SOUP_CURRY("soup_curry", "อาหารต้ม/แกง", List.of(
            "เมนูต้ม", "เมนูแกง", "แกงจืด", "เมนูแกงกะทิ", "เมนูซุป", "แกงใต้", "เมนูแกงฟักทอง", "เมนูหม้อไฟ")),
    NOODLE("noodle", "ก๋วยเตี๋ยว", List.of(
            "เมนูเส้น", "เมนูวุ้นเส้น", "เมนูผัดหมี่", "ก๋วยเตี๋ยวคั่วไก่", "ยำมาม่า", "เมนูสปาเก็ตตี้"));

    private static final Map<String, FoodPreference> BY_KEY =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(FoodPreference::key, Function.identity()));

    private final String key;
    private final String labelTh;
    private final List<String> tags;

    FoodPreference(String key, String labelTh, List<String> tags) {
        this.key = key;
        this.labelTh = labelTh;
        this.tags = tags;
    }

    public String key() {
        return key;
    }

    public String labelTh() {
        return labelTh;
    }

    public List<String> tags() {
        return tags;
    }

    public static Optional<FoodPreference> fromKey(String key) {
        return Optional.ofNullable(BY_KEY.get(key));
    }

    /** tag ทั้งหมดของ key ที่เลือก (ไม่ซ้ำ). key ที่ไม่รู้จักถูกข้าม */
    public static Set<String> tagsFor(Collection<String> keys) {
        Set<String> out = new LinkedHashSet<>();
        if (keys != null) {
            keys.forEach(k -> fromKey(k).ifPresent(p -> out.addAll(p.tags)));
        }
        return out;
    }

    /**
     * ตรวจรายการ key จาก client: ต้องมีอย่างน้อย 1, เป็น key ที่รู้จัก, ไม่ซ้ำ.
     * คืนข้อความ error ภาษาไทย หรือ null ถ้าผ่าน
     */
    public static String problem(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return "กรุณาเลือกความชอบอย่างน้อย 1 ข้อ";
        }
        Set<String> seen = new HashSet<>();
        for (String k : keys) {
            if (k == null || !BY_KEY.containsKey(k)) {
                return "ตัวเลือกความชอบไม่ถูกต้อง: " + k;
            }
            if (!seen.add(k)) {
                return "ตัวเลือกความชอบซ้ำ: " + k;
            }
        }
        return null;
    }
}
