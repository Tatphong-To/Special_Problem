package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แปลงข้อความภาษาไทยเป็น {@link Conditions} ด้วยกฎคำสำคัญ (ai-recommend-rules.yml) — deterministic, ไม่มี state.
 * <ol>
 *   <li>จำนวน: ตัวเลข/เลขไทย/คำ ต้องอยู่คู่กับหน่วย (เมนู อย่าง จาน ตัวเลือก แบบ) หรือหลัง "ขออีก" — "50 บาท", "3 วัน" ไม่นับ</li>
 *   <li>คำปฏิเสธ ("ไม่กินหมู", "ไม่เผ็ด", "แพ้กุ้ง") → ข้อห้าม แล้วลบช่วงนั้นออกก่อนหาเงื่อนไขบวก</li>
 *   <li>วัตถุดิบ/เมนู (ยาวก่อน) → มื้อ → ความชอบ (คำพ้อง)</li>
 *   <li>ประเภทเมนูที่ปกติไม่แนะนำ (เครื่องดื่ม ซอส ขนมขบเคี้ยว ...) ถูกปลดล็อกเมื่อพูดถึงเอง — words = ขอประเภทนั้น,
 *       allow-words = ปลดล็อกอย่างเดียว; "ไม่เอาเครื่องดื่ม" ไม่ปลดล็อก</li>
 * </ol>
 * history: ข้อห้ามสะสมทุกข้อความ; เงื่อนไขบวกใช้ของข้อความล่าสุด ถ้าข้อความล่าสุดไม่มีเงื่อนไขบวกเลย (ถามต่อ เช่น
 * "ไม่เอาหมูนะ", "ขออีก 2") จึงใช้ของข้อความก่อนหน้า; ข้อความใหม่ที่ขัดกับเก่าให้ใช้ข้อความใหม่
 */
public class ConditionParser {

    public static final String MAX_NOTICE_TEMPLATE = "แนะนำได้สูงสุดครั้งละ %d เมนู";
    private static final Pattern CLAUSE_END = Pattern.compile("[\\s,.;:!?…()\\[\\]\"'“”]");
    private static final int NEGATION_WINDOW = 24;

    private final AiRecommendProperties p;
    private final List<String> vocabulary;              // วัตถุดิบ/เมนู เรียงยาว → สั้น
    private final List<Map.Entry<String, String>> prefWords;   // คำ → key เรียงยาว → สั้น
    private final List<String> negations;
    private final List<Map.Entry<String, String>> categoryWords;   // คำ → key (ขอประเภทนั้น) เรียงยาว → สั้น
    private final List<Map.Entry<String, String>> allowWords;      // คำ → key (ปลดล็อกอย่างเดียว)
    private final Pattern countPattern;
    private final Pattern continuePattern;
    private final Map<String, Integer> numberWords = new HashMap<>();

    public ConditionParser(AiRecommendProperties p, Collection<String> extraVocabulary) {
        this.p = p;
        Set<String> vocab = new LinkedHashSet<>(p.includeWords());
        vocab.addAll(extraVocabulary);
        this.vocabulary = vocab.stream().filter(w -> !w.isBlank()).sorted(byLengthDesc()).toList();
        List<Map.Entry<String, String>> pw = new ArrayList<>();
        p.preferenceWords().forEach((key, words) -> words.forEach(w -> pw.add(Map.entry(w, key))));
        pw.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> -e.getKey().length()));
        this.prefWords = pw;
        this.negations = p.negationPrefixes().stream().sorted(byLengthDesc()).toList();
        List<Map.Entry<String, String>> cw = new ArrayList<>(), aw = new ArrayList<>();
        p.menuCategories().forEach(cat -> {
            cat.words().forEach(w -> cw.add(Map.entry(w.toLowerCase(Locale.ROOT), cat.key())));
            cat.allowWords().forEach(w -> aw.add(Map.entry(w.toLowerCase(Locale.ROOT), cat.key())));
        });
        cw.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> -e.getKey().length()));
        aw.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> -e.getKey().length()));
        this.categoryWords = cw;
        this.allowWords = aw;
        p.numberWords().forEach(n -> numberWords.put(n.word(), n.value()));
        String num = "(-?[0-9]+|-?[๐-๙]+|(?:สิบ)?(?:" + String.join("|", numberWords.keySet().stream()
                .filter(w -> !w.equals("สิบ")).sorted(byLengthDesc()).toList()) + ")|สิบ)";
        String units = String.join("|", p.countUnits());
        this.countPattern = Pattern.compile(num + "\\s*(?:" + units + ")");
        this.continuePattern = Pattern.compile("(?:" + String.join("|", p.continuePhrases()) + ")\\s*" + num);
    }

    // ---------------- public ----------------

    public Conditions parse(String message, List<String> previousUserMessages) {
        Parsed cur = parseOne(norm(message));
        Set<String> prefs = new LinkedHashSet<>(), incl = new LinkedHashSet<>(), excl = new LinkedHashSet<>(),
                exclPref = new LinkedHashSet<>(), cats = new LinkedHashSet<>(), allowed = new LinkedHashSet<>();
        String meal = null;
        boolean anyFood = cur.food;
        for (String prev : previousUserMessages == null ? List.<String>of() : previousUserMessages) {
            Parsed h = parseOne(norm(prev));
            anyFood |= h.food;
            apply(h, prefs, incl, excl, exclPref, cats, allowed);
            if (h.meal != null) meal = h.meal;
        }
        if (cur.hasPositive()) {   // ข้อความใหม่มีเงื่อนไขบวก → ใช้ของใหม่แทน
            prefs.clear();
            incl.clear();
            cats.clear();
            allowed.clear();
            meal = null;
        }
        apply(cur, prefs, incl, excl, exclPref, cats, allowed);
        if (cur.meal != null) meal = cur.meal;

        List<String> notices = new ArrayList<>();
        int count = cur.count == null ? (cur.broad ? p.broadCount() : p.defaultCount()) : cur.count;
        if (count <= 0) count = p.defaultCount();
        if (count > p.maxCount()) {
            count = p.maxCount();
            notices.add(String.format(MAX_NOTICE_TEMPLATE, p.maxCount()));
        }
        boolean food = cur.food || (anyFood && cur.continuation) || cur.hasPositive() || !cur.excl.isEmpty()
                || !cur.exclPref.isEmpty() || cur.count != null || cur.broad;
        return new Conditions(Set.copyOf(prefs), Set.copyOf(incl), Set.copyOf(excl), Set.copyOf(exclPref), meal, count,
                List.copyOf(cur.unsupported), food, List.copyOf(notices), Set.copyOf(cats), Set.copyOf(allowed));
    }

    // ---------------- one message ----------------

    private static final class Parsed {
        Integer count;
        boolean broad;
        boolean continuation;
        final Set<String> prefs = new LinkedHashSet<>(), incl = new LinkedHashSet<>(), excl = new LinkedHashSet<>(),
                exclPref = new LinkedHashSet<>(), cats = new LinkedHashSet<>(), allowed = new LinkedHashSet<>(),
                exclCats = new LinkedHashSet<>();
        String meal;
        final List<String> unsupported = new ArrayList<>();
        boolean food;

        boolean hasPositive() {
            return !prefs.isEmpty() || !incl.isEmpty() || meal != null || !cats.isEmpty();
        }
    }

    Parsed parseOne(String text) {
        Parsed r = new Parsed();
        StringBuilder t = new StringBuilder(text);

        // สิ่งที่ทำไม่ได้ (ตรวจก่อนลบส่วนใดๆ)
        p.unsupported().forEach((key, u) -> {
            if (u.words().stream().anyMatch(text::contains)) r.unsupported.add(key);
        });

        // จำนวน
        Matcher cm = continuePattern.matcher(t);
        if (cm.find()) {
            r.count = toNumber(cm.group(1));
            r.continuation = true;
            blank(t, cm.start(), cm.end());
        } else {
            Matcher m = countPattern.matcher(t);
            if (m.find()) {
                r.count = toNumber(m.group(1));
                blank(t, m.start(), m.end());
            }
        }
        if (r.count == null && p.broadCountPhrases().stream().anyMatch(text::contains)) r.broad = true;
        if (!r.continuation && p.continuePhrases().stream().anyMatch(ph -> text.startsWith(ph))) r.continuation = true;

        // คำปฏิเสธ → ข้อห้าม แล้วลบช่วงนั้น
        for (String neg : negations) {
            int from = 0, at;
            while ((at = t.indexOf(neg, from)) >= 0) {
                int start = at + neg.length();
                int s = start;
                while (s < t.length() && t.charAt(s) == ' ') s++;
                int end = Math.min(t.length(), s + NEGATION_WINDOW);
                Matcher e = CLAUSE_END.matcher(t).region(s, end);
                if (e.find()) end = e.start();
                String clause = t.substring(s, end);
                boolean found = false;
                String rest = clause;
                for (String w : vocabulary) {
                    if (rest.contains(w)) {
                        r.excl.add(w);
                        rest = rest.replace(w, " ");
                        found = true;
                    }
                }
                for (Map.Entry<String, String> pw : prefWords) {
                    if (rest.contains(pw.getKey())) {
                        r.exclPref.add(pw.getValue());
                        rest = rest.replace(pw.getKey(), " ");
                        found = true;
                    }
                }
                for (Map.Entry<String, String> cw : categoryWords) {   // "ไม่เอาเครื่องดื่ม" → ไม่ปลดล็อก (และยกเลิกที่เคยขอ)
                    if (rest.contains(cw.getKey())) {
                        r.exclCats.add(cw.getValue());
                        rest = rest.replace(cw.getKey(), " ");
                        found = true;
                    }
                }
                if (found) blank(t, at, end);
                from = Math.max(at + 1, found ? end : at + neg.length());
            }
        }

        // ประเภทเมนูที่พูดถึง (ตรวจก่อนลบคำวัตถุดิบ/ความชอบ — "ของหวาน" เป็นทั้งความชอบและคำปลดล็อก)
        for (Map.Entry<String, String> cw : categoryWords) {
            if (t.indexOf(cw.getKey()) >= 0) {
                r.cats.add(cw.getValue());
                r.allowed.add(cw.getValue());
            }
        }
        for (Map.Entry<String, String> aw : allowWords) if (t.indexOf(aw.getKey()) >= 0) r.allowed.add(aw.getValue());
        r.cats.removeAll(r.exclCats);
        r.allowed.removeAll(r.exclCats);

        // เงื่อนไขบวก: วัตถุดิบ/เมนู → มื้อ → ความชอบ
        for (String w : vocabulary) {
            int i = t.indexOf(w);
            if (i >= 0) {
                r.incl.add(w);
                while (i >= 0) {
                    blank(t, i, i + w.length());
                    i = t.indexOf(w);
                }
            }
        }
        outer:
        for (var e : p.mealTimes().entrySet()) {
            for (String w : e.getValue().words().stream().sorted(byLengthDesc()).toList()) {
                int i = t.indexOf(w);
                if (i >= 0) {
                    r.meal = e.getKey();
                    blank(t, i, i + w.length());
                    break outer;
                }
            }
        }
        for (Map.Entry<String, String> pw : prefWords) {
            int i = t.indexOf(pw.getKey());
            if (i >= 0) {
                r.prefs.add(pw.getValue());
                blank(t, i, i + pw.getKey().length());
            }
        }
        r.food = r.hasPositive() || !r.excl.isEmpty() || !r.exclPref.isEmpty()
                || p.foodWords().stream().anyMatch(text::contains);
        return r;
    }

    private static void apply(Parsed h, Set<String> prefs, Set<String> incl, Set<String> excl, Set<String> exclPref,
                              Set<String> cats, Set<String> allowed) {
        cats.removeAll(h.exclCats);
        allowed.removeAll(h.exclCats);
        cats.addAll(h.cats);
        allowed.addAll(h.allowed);
        excl.removeAll(h.incl);
        exclPref.removeAll(h.prefs);
        prefs.removeAll(h.exclPref);
        incl.removeAll(h.excl);
        prefs.addAll(h.prefs);
        incl.addAll(h.incl);
        excl.addAll(h.excl);
        exclPref.addAll(h.exclPref);
    }

    // ---------------- helpers ----------------

    Integer toNumber(String s) {
        String d = s.chars().mapToObj(c -> c >= '๐' && c <= '๙' ? String.valueOf((char) ('0' + c - '๐')) : String.valueOf((char) c))
                .reduce("", String::concat);
        if (d.matches("-?[0-9]+")) {
            try {
                return Integer.parseInt(d);
            } catch (NumberFormatException e) {
                return Integer.MAX_VALUE;
            }
        }
        int total = 0;
        String rest = s;
        if (rest.startsWith("สิบ")) {
            total = 10;
            rest = rest.substring("สิบ".length());
        }
        if (!rest.isEmpty()) {
            Integer v = numberWords.get(rest);
            if (v == null) return null;
            total = total == 10 ? 10 + v : v;
        }
        return total;
    }

    private static void blank(StringBuilder t, int start, int end) {
        for (int i = start; i < end; i++) t.setCharAt(i, ' ');
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace("ํา", "ำ").replaceAll("\\s+", " ").strip();
    }

    private static Comparator<String> byLengthDesc() {
        return Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder());
    }
}
