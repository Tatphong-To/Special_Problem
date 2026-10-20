package com.food.backend.service.recipe;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.config.RecipeDisplayProperties;
import com.food.backend.config.RecipeDisplayProperties.Highlight;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แปลงข้อมูลดิบของ recipe (ชื่อบทความ aroifin, tags, ขั้นตอน) เป็นค่าที่แสดงผลได้ —
 * ใช้ร่วมกันระหว่างการ์ดผลสุ่มและหน้ารายละเอียด. ไม่มีข้อมูล → คืน null/ว่าง (ห้ามแต่งค่าเอง).
 */
@Component
public class RecipePresentation {

    /** ป้ายที่ส่งให้ frontend */
    public record Chip(String label, String icon) {
    }

    private static final Pattern LEADING_STEP_NUMBER = Pattern.compile("^\\s*\\d{1,3}\\s*[.)]?\\s+");
    private static final Pattern LEADING_COUNT = Pattern.compile("[0-9๐-๙]+\\s*");
    private static final int MIN_SHORT_NAME = 3;
    private static final String QUOTE_CHARS = "\"'“”‘’«»「」";
    private static final Pattern QUOTED_NAME = Pattern.compile("[\"“‘«「]([^\"”’»」]{1,60})[\"”’»」]");
    private static final Pattern EDGE_QUOTES = Pattern.compile("^[" + QUOTE_CHARS + "]+|[" + QUOTE_CHARS + "]+$");
    /** คำที่มีอักษรอังกฤษอย่างน้อย 1 ตัว (B-52, Tteok) ต่อกันด้วยช่องว่าง */
    private static final String LATIN_WORD = "[A-Za-z0-9'&.\\-]*[A-Za-z][A-Za-z0-9'&.\\-]*";
    private static final Pattern LEADING_LATIN_WORDS = Pattern.compile(LATIN_WORD + "(?:\\s+" + LATIN_WORD + ")*");

    private final RecipeDisplayProperties props;
    private final RecipeOverrides overrides;

    /** เทสต์ที่ไม่มีชั้นทับของแอดมิน */
    public RecipePresentation(RecipeDisplayProperties props) {
        this(props, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public RecipePresentation(RecipeDisplayProperties props, RecipeOverrides overrides) {
        this.props = props;
        this.overrides = overrides;
    }

    /** ชื่อสั้นของเมนู: ที่แอดมินตั้ง (recipe_override.short_name) ก่อน ไม่มี → ตัดจากชื่อบทความ ({@link #shortName(String)}) */
    public String shortName(java.util.UUID menuId, String title) {
        String set = overrides == null ? null : overrides.shortName(menuId);
        return set != null ? set : shortName(title);
    }

    /**
     * ชื่อสั้นจากชื่อบทความ: ตัดคำนำหน้า ("วิธีทำ", "แจกสูตร", ...) แล้วเอาวลีแรกก่อนช่องว่าง
     * เช่น "วิธีทำ หมูย่างเกาหลี เนื้อนุ่ม..." → "หมูย่างเกาหลี". สั้นเกินไป → ใช้ชื่อเต็ม (ตัดคำนำหน้าแล้ว)
     */
    public String shortName(String title) {
        if (title == null || title.isBlank()) {
            return title;
        }
        String t = normalize(title).strip();
        // ตัดซ้ำจนหมด: "แจกสูตร วิธีทำไก่ทอด", "สูตรวิธีทำ ชาบู", "5 สูตรพิซซ่า" (ตัวเลขนำ เฉพาะเมื่อตามด้วยคำนำหน้า)
        boolean changed = true;
        while (changed && !t.isEmpty()) {
            changed = false;
            var count = LEADING_COUNT.matcher(t);
            if (count.lookingAt() && startsWithPrefix(t.substring(count.end()))) {
                t = t.substring(count.end());
            }
            for (String prefix : props.namePrefixes()) {
                if (t.startsWith(prefix)) {
                    t = t.substring(prefix.length()).strip();
                    changed = true;
                    break;
                }
            }
        }
        // ชื่อในเครื่องหมายคำพูด: “สังขยาฟักทอง” ไม่ใส่แป้ง → สังขยาฟักทอง (ข้างในมีช่องว่างได้)
        Matcher quoted = QUOTED_NAME.matcher(t);
        if (quoted.lookingAt() && !quoted.group(1).isBlank()) {
            return quoted.group(1).strip();
        }
        // ชื่อภาษาอังกฤษหลายคำ: "Butter Tteok ขนมสุดไวรัล" → "Butter Tteok" (คำอังกฤษที่ติดกันจนถึงคำไทยคำแรก)
        Matcher latin = LEADING_LATIN_WORDS.matcher(t);
        if (latin.lookingAt()) {
            return stripQuotes(latin.group());
        }
        int space = t.indexOf(' ');
        String first = stripQuotes(space > 0 ? t.substring(0, space) : t);
        return first.length() >= MIN_SHORT_NAME ? first : (t.isEmpty() ? title.strip() : t);
    }

    private static String stripQuotes(String s) {
        return EDGE_QUOTES.matcher(s).replaceAll("").strip();
    }

    /**
     * คำอธิบายสำหรับแสดงผล: ตัดคำนำหน้า ("วิธีทำ") ออกจากต้นข้อความ — ว่าง → null
     */
    public String description(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String d = normalize(raw).strip();
        List<String> prefixes = props.descriptionPrefixes() == null ? List.of() : props.descriptionPrefixes();
        for (String prefix : prefixes) {
            if (d.startsWith(prefix)) {
                d = d.substring(prefix.length()).strip();
                break;
            }
        }
        return d.isEmpty() ? null : d;
    }

    /**
     * ข้อมูลต้นทางบางบทความพิมพ์ "ำ" เป็น นิคหิต+สระอา ("วิธีทํา") — รวมเป็นตัวเดียวก่อนเทียบคำนำหน้า
     */
    private boolean startsWithPrefix(String s) {
        return props.namePrefixes().stream().anyMatch(s::startsWith);
    }

    static String normalize(String s) {
        return s.replace("ํา", "ำ"); // นิคหิต + สระอา → สระอำ
    }

    /** ป้ายจาก tag ตามลำดับใน config ไม่เกิน {@code limit} */
    public List<Chip> highlights(JsonNode tags, int limit) {
        Set<String> tagSet = new HashSet<>();
        if (tags != null && tags.isArray()) {
            tags.forEach(t -> tagSet.add(t.asText()));
        }
        List<Chip> out = new ArrayList<>();
        for (Highlight h : props.highlights()) {
            if (out.size() >= limit) break;
            if (h.tags().stream().anyMatch(tagSet::contains)) {
                out.add(new Chip(h.label(), h.icon()));
            }
        }
        return out;
    }

    /** ป้ายทั้งหมด (แคลอรี่ + highlights) ไม่เกิน maxChips — ยังไม่มีแคลอรี่รายเมนู → highlights ล้วน */
    public List<Chip> highlights(JsonNode tags, boolean hasCalories) {
        return highlights(tags, Math.max(0, props.maxChips() - (hasCalories ? 1 : 0)));
    }

    /** เนื้อหาขั้นตอนโดยตัดเลขข้อที่ซ้ำมาจากต้นทาง ("1 นำซี่โครงหมู..." → "นำซี่โครงหมู...") */
    public String stepText(String instruction) {
        if (instruction == null) return null;
        String s = LEADING_STEP_NUMBER.matcher(instruction).replaceFirst("").strip();
        return s.isEmpty() ? null : s;
    }

    /** คืน URL เฉพาะ http/https ที่ parse ได้ — อย่างอื่น (javascript:, data:, ว่าง) → null */
    public static String safeHttpUrl(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            URI uri = URI.create(url.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null ? uri.toString() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
