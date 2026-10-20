package com.food.backend.service.recipe;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ประเภทเมนู (ตัวกรองหน้า /admin/menus) — กฎเดียวกับคอลัมน์ "ประเภท" ใน recipe_images/checklist.xlsx
 * (scraper/processing/images/build_checklist.py: dish_type) แก้ที่ใดต้องแก้อีกที่ด้วย:
 * tag เครื่องดื่ม/ของหวาน → คำขึ้นต้นชื่อสั้น → tag อื่น → คำในชื่อ → "อื่น ๆ"
 */
public final class DishType {

    public static final String OTHER = "อื่น ๆ";

    private record Rule(String label, Set<String> words) {
    }

    private static final List<Rule> TAGS_FIRST = List.of(
            new Rule("เครื่องดื่ม", Set.of("เมนูเครื่องดื่ม")),
            new Rule("ของหวาน", Set.of("เมนูของหวาน", "ขนมไทย", "เมนูเบเกอรี่", "ขนมแป้งข้าวเจ้า")));

    /** ลำดับสำคัญ: เส้นก่อนผัด (ผัดไทย, ผัดซีอิ๊ว) */
    private static final List<Map.Entry<String, List<String>>> PREFIXES = List.of(
            Map.entry("ก๋วยเตี๋ยว/เส้น", List.of("ก๋วยเตี๋ยว", "บะหมี่", "ราดหน้า", "ขนมจีน", "สปาเก็ตตี้", "เส้น", "หมี่", "มาม่า",
                    "ผัดไทย", "ผัดซีอิ๊ว", "เกาเหลา", "ข้าวซอย", "เย็นตาโฟ", "สุกี้")),
            Map.entry("ยำ/ตำ", List.of("ยำ", "ตำ", "ส้มตำ", "ลาบ", "พล่า", "น้ำตก", "ก้อย")),
            Map.entry("แกง", List.of("แกง", "ฉู่ฉี่", "พะแนง", "มัสมั่น", "ฮังเล")),
            Map.entry("ต้ม", List.of("ต้ม", "ซุป", "โจ๊ก", "ข้าวต้ม", "ต้มยำ", "ต้มข่า")),
            Map.entry("ผัด", List.of("ผัด", "กะเพรา", "คั่ว")),
            Map.entry("ทอด", List.of("ทอด")),
            Map.entry("ปิ้ง/ย่าง", List.of("ย่าง", "ปิ้ง")),
            Map.entry("นึ่ง", List.of("นึ่ง")),
            Map.entry("อบ", List.of("อบ")));

    private static final List<Rule> TAGS = List.of(
            new Rule("ก๋วยเตี๋ยว/เส้น", Set.of("เมนูเส้น")),
            new Rule("แกง", Set.of("เมนูแกง")),
            new Rule("ต้ม", Set.of("เมนูต้ม")),
            new Rule("ยำ/ตำ", Set.of("เมนูยำ/ตำ", "เมนูยำ")),
            new Rule("ผัด", Set.of("เมนูผัด")),
            new Rule("ทอด", Set.of("เมนูทอด")),
            new Rule("ปิ้ง/ย่าง", Set.of("เมนูปิ้ง/ย่าง")),
            new Rule("อบ", Set.of("เมนูอบ")),
            new Rule("นึ่ง", Set.of("เมนูนึ่ง")),
            new Rule("จานเดียว", Set.of("อาหารจานเดียว", "อาหารตามสั่ง", "เมนูข้าวราดแกง")),
            new Rule("ของว่าง", Set.of("อาหารว่าง", "ของกินเล่น", "เมนูกับแกล้ม")));

    private static final List<Map.Entry<String, String>> CONTAINS = List.of(
            Map.entry("ทอด", "ทอด"), Map.entry("ผัด", "ผัด"), Map.entry("ปิ้ง/ย่าง", "ย่าง"), Map.entry("ต้ม", "ต้ม"),
            Map.entry("แกง", "แกง"), Map.entry("นึ่ง", "นึ่ง"), Map.entry("อบ", "อบ"), Map.entry("จานเดียว", "ข้าว"));

    /** ทุกประเภทตามลำดับที่แสดงในตัวกรอง */
    public static final List<String> ALL = List.of("ก๋วยเตี๋ยว/เส้น", "ยำ/ตำ", "แกง", "ต้ม", "ผัด", "ทอด", "ปิ้ง/ย่าง", "นึ่ง",
            "อบ", "จานเดียว", "ของว่าง", "ของหวาน", "เครื่องดื่ม", OTHER);

    private DishType() {
    }

    /** @param name ชื่อสั้นของเมนู */
    public static String of(Set<String> tags, String name) {
        String n = name == null ? "" : name.strip();
        for (Rule r : TAGS_FIRST) if (r.words().stream().anyMatch(tags::contains)) return r.label();
        for (var p : PREFIXES) if (p.getValue().stream().anyMatch(n::startsWith)) return p.getKey();
        for (Rule r : TAGS) if (r.words().stream().anyMatch(tags::contains)) return r.label();
        for (var c : CONTAINS) if (n.contains(c.getValue())) return c.getKey();
        return OTHER;
    }
}
