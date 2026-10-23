package com.food.backend.service.recipe;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * กฎคำในชื่อวัตถุดิบ/ชื่อเมนู: ตรงถ้าข้อความเท่ากับคำใน exact ทั้งข้อความ หรือมีคำใน words หลังลบวลี except ออก (ยาวก่อน)
 * — "น้ำปูนใส" ไม่ใช่ "ปู", "ไข่ไก่" ไม่ใช่ "ไก่". ใช้ร่วมกันระหว่างอาหารที่แพ้ (allergens.yml) กับอาหารมังสวิรัติ/เจ (ai-recommend-rules.yml)
 * คำทั้งหมดเก็บแบบ normalize แล้ว (trim + ตัวพิมพ์เล็ก); ข้อความที่ส่งเข้ามาต้อง {@link #norm} ก่อน
 */
public record TextRule(List<String> words, List<String> exact, List<String> except) {

    public TextRule {
        words = normAll(words, false);
        exact = normAll(exact, false);
        except = normAll(except, true);
    }

    /** text (normalize แล้ว) ตรงกฎนี้ไหม */
    public boolean hits(String text) {
        for (String e : exact) if (text.equals(e)) return true;
        return word(text) != null;
    }

    /** คำแรกใน words ที่พบหลังลบ except — ไม่พบ = null */
    public String word(String text) {
        String cleaned = strip(text);
        for (String w : words) if (cleaned.contains(w)) return w;
        return null;
    }

    /** ลบวลียกเว้นออก (ยาวก่อน) */
    public String strip(String text) {
        String s = text;
        for (String e : except) s = s.replace(e, " ");
        return s;
    }

    public static String norm(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
    }

    private static List<String> normAll(List<String> xs, boolean longestFirst) {
        if (xs == null) return List.of();
        var out = xs.stream().map(TextRule::norm).filter(x -> !x.isEmpty());
        return (longestFirst ? out.sorted(Comparator.comparingInt(String::length).reversed()) : out).toList();
    }
}
