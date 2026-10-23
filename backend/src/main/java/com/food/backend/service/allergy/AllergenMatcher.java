package com.food.backend.service.allergy;

import com.food.backend.config.AllergenProperties;
import com.food.backend.config.AllergenProperties.Item;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * เทียบอาหารที่แพ้กับวัตถุดิบ/ชื่อเมนูสั้น ตามกฎใน allergens.yml (ไม่แตะ DB).
 * ผลลัพธ์ = สิ่งที่ตรง เรียงตามลำดับวัตถุดิบในสูตร (ชื่อวัตถุดิบเต็ม; ตรงแค่ชื่อเมนู → คำที่ตรง)
 */
@Component
public class AllergenMatcher {

    private final Map<String, Item> items = new LinkedHashMap<>();
    private final AllergenProperties props;

    public AllergenMatcher(AllergenProperties props) {
        this.props = props;
        props.items().forEach(i -> items.put(i.key(), i));
    }

    public Set<String> keys() {
        return items.keySet();
    }

    public List<Item> options() {
        return List.copyOf(items.values());
    }

    public AllergenProperties props() {
        return props;
    }

    public List<String> matches(String shortName, List<String> ingredients, Allergies a) {
        if (a == null || a.isEmpty()) return List.of();
        Set<String> out = new LinkedHashSet<>();
        for (String ing : ingredients) {
            if (ing != null && hits(ing, a)) out.add(ing.strip());
        }
        if (shortName != null) {
            // ตรงที่ชื่อเมนู: เพิ่มคำเฉพาะเมื่อยังไม่มีวัตถุดิบที่ตรงซึ่งมีคำนั้นอยู่แล้ว (กันซ้ำ "กุ้งเสียบ, กุ้ง")
            for (String w : nameHits(shortName, a)) {
                if (out.stream().noneMatch(x -> norm(x).contains(norm(w)))) out.add(w);
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * อาหารที่แพ้ที่ทำให้เมนูนี้ถูกตัด: label ของ key มาตรฐาน (เช่น "กุ้ง") หรือคำที่ผู้ใช้เพิ่มเอง — ตามลำดับในโปรไฟล์
     */
    public List<String> causes(String shortName, List<String> ingredients, Allergies a) {
        if (a == null || a.isEmpty()) return List.of();
        List<String> texts = new ArrayList<>();
        for (String ing : ingredients) if (ing != null) texts.add(norm(ing));
        String name = norm(shortName);
        List<String> out = new ArrayList<>();
        for (String key : a.keys()) {
            Item item = items.get(key);
            if (item == null) continue;
            boolean hit = texts.stream().anyMatch(t -> hitsItem(t, item));
            if (!hit && !name.isEmpty()) {
                String cleaned = strip(name, item);
                hit = item.words().stream().anyMatch(w -> cleaned.contains(norm(w)));
            }
            if (hit) out.add(item.label());
        }
        for (String c : a.custom()) {
            String w = norm(c);
            if (w.isEmpty()) continue;
            if (name.contains(w) || texts.stream().anyMatch(t -> t.contains(w))) out.add(c.strip());
        }
        return out;
    }

    public boolean blocked(String shortName, List<String> ingredients, Allergies a) {
        return !matches(shortName, ingredients, a).isEmpty();
    }

    /** ผลของ {@link #chatKeys}: key ที่แพ้ + ข้อความแจ้ง (คำรวมที่ตัดหลายชนิด) */
    public record ChatAllergens(Set<String> keys, List<String> notices) {
        public static final ChatAllergens NONE = new ChatAllergens(Set.of(), List.of());

        public boolean isEmpty() {
            return keys.isEmpty();
        }
    }

    /**
     * วลีหลัง "แพ้" ในแชต AI → key ของ allergens.yml. ชนิดเฉพาะ (chat-words หลังลบ except + chat-except) ก่อน;
     * คำรวม (chat-groups เช่น "ถั่ว", "อาหารทะเล") นับเฉพาะส่วนที่ไม่ใช่คำของชนิดเฉพาะ ("ถั่วลิสง" = ถั่วลิสงอย่างเดียว)
     */
    public ChatAllergens chatKeys(String clause) {
        String text = norm(clause);
        if (text.isEmpty()) return ChatAllergens.NONE;
        Set<String> keys = new LinkedHashSet<>();
        String rest = text;
        for (Item item : items.values()) {
            String view = text;
            List<String> ex = new ArrayList<>(item.except());
            ex.addAll(item.chatExcept());
            ex.sort((x, y) -> y.length() - x.length());
            for (String e : ex) view = view.replace(norm(e), " ");
            for (String w : item.chatWords()) {
                if (view.contains(norm(w))) {
                    keys.add(item.key());
                    rest = rest.replace(norm(w), " ");
                }
            }
        }
        List<String> notices = new ArrayList<>();
        String others = rest;
        for (var g : props.chatGroups()) {
            if (g.words().stream().anyMatch(w -> others.contains(norm(w)))) {
                g.keys().stream().filter(items::containsKey).forEach(keys::add);
                if (g.notice() != null && !g.notice().isBlank()) notices.add(g.notice());
            }
        }
        return keys.isEmpty() ? ChatAllergens.NONE : new ChatAllergens(Set.copyOf(keys), List.copyOf(notices));
    }

    /** กฎของ key เหล่านี้ (ไม่รู้จัก → ข้าม) — ใช้ตรวจคำตอบของ LLM ว่าเอ่ยถึงของที่แพ้ไหม */
    public List<Item> items(java.util.Collection<String> keys) {
        return keys.stream().map(items::get).filter(java.util.Objects::nonNull).toList();
    }

    private boolean hits(String text, Allergies a) {
        String t = norm(text);
        for (String key : a.keys()) {
            Item item = items.get(key);
            if (item != null && hitsItem(t, item)) return true;
        }
        for (String c : a.custom()) {
            String w = norm(c);
            if (!w.isEmpty() && t.contains(w)) return true;
        }
        return false;
    }

    /** ชื่อเมนูสั้นตรงกับอะไร → คืนคำ (label ของ key หรือคำที่ผู้ใช้พิมพ์) */
    private List<String> nameHits(String shortName, Allergies a) {
        String t = norm(shortName);
        List<String> out = new ArrayList<>();
        for (String key : a.keys()) {
            Item item = items.get(key);
            if (item == null) continue;
            String cleaned = strip(t, item);
            for (String w : item.words()) {
                if (cleaned.contains(norm(w))) { out.add(w); break; }
            }
        }
        for (String c : a.custom()) {
            String w = norm(c);
            if (!w.isEmpty() && t.contains(w)) out.add(c.strip());
        }
        return out;
    }

    private static boolean hitsItem(String t, Item item) {
        for (String e : item.exact()) if (t.equals(norm(e))) return true;
        String cleaned = strip(t, item);
        for (String w : item.words()) if (cleaned.contains(norm(w))) return true;
        return false;
    }

    /** ลบวลียกเว้นออกก่อน (ยาวก่อน) — "น้ำปูนใส" ไม่ใช่ "ปู" */
    private static String strip(String t, Item item) {
        String s = t;
        List<String> ex = new ArrayList<>(item.except());
        ex.sort((x, y) -> y.length() - x.length());
        for (String e : ex) s = s.replace(norm(e), " ");
        return s;
    }

    static String norm(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
    }
}
