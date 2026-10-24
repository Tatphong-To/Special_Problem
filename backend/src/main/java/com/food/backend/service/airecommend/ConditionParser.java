package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.service.allergy.AllergenMatcher;
import com.food.backend.service.recipe.TextRule;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แปลงข้อความภาษาไทยเป็น {@link Conditions} ด้วยกฎคำสำคัญ (ai-recommend-rules.yml) — deterministic, ไม่มี state.
 * <ol>
 *   <li>วลีบอกเวลา (timing-phrase-patterns เช่น "หลังข้าว", "ก่อนกินข้าว") ถูกลบก่อน — ไม่ใช่สิ่งที่อยากกิน</li>
 *   <li>จำนวน: ตัวเลข/เลขไทย/คำ ต้องอยู่คู่กับหน่วย (เมนู อย่าง จาน ตัวเลือก แบบ) หรือหลัง "ขออีก" — "50 บาท", "3 วัน" ไม่นับ</li>
 *   <li>คำปฏิเสธ ("ไม่กินหมู", "ไม่เผ็ด", "แพ้กุ้ง") → ข้อห้าม แล้วลบช่วงนั้นออกก่อนหาเงื่อนไขบวก;
 *       คำใน allergy-negations ("แพ้") → อาหารที่แพ้ตาม allergens.yml ด้วย (allergenKeys — ตัดวัตถุดิบแฝงเหมือนโปรไฟล์);
 *       คำปฏิเสธท้ายวลี (negation-suffixes: "กินเผ็ดไม่ได้") → ข้อห้ามของคำก่อนหน้า; ข้อความเดียวทั้งขอและห้าม → ห้ามชนะ</li>
 *   <li>วัตถุดิบ/เมนู (ยาวก่อน) → มื้อ → ความชอบ (คำพ้อง); อาหารมังสวิรัติ/เจ (diets) จากข้อความเต็ม — ข้อห้ามสะสมเหมือนอาหารที่แพ้</li>
 *   <li>มื้อ: เก็บทุกมื้อตามลำดับที่พิมพ์ (คำมื้อมีเว้นวรรคแทรกได้, คำยืนเดี่ยวเช่น "กลาง", "ทั้งวัน" = เช้า+กลางวัน+เย็น);
 *       หลายมื้อ → count = จำนวนต่อมื้อ ไม่เกิน max-count-per-meal. คำสะกดผิดที่พบบ่อยแก้ก่อนแปลง (typo-fixes)</li>
 *   <li>ประเภทเมนูที่ปกติไม่แนะนำ (เครื่องดื่ม ซอส ขนมขบเคี้ยว ...) ถูกปลดล็อกเมื่อพูดถึงเอง — words = ขอประเภทนั้น,
 *       allow-words = ปลดล็อกอย่างเดียว; "ไม่เอาเครื่องดื่ม" ไม่ปลดล็อก</li>
 * </ol>
 * history: ข้อห้าม (รวมอาหารที่แพ้) สะสมทุกข้อความ; เงื่อนไขบวกใช้ของข้อความล่าสุด ถ้าข้อความล่าสุดไม่มีเงื่อนไขบวกเลย (ถามต่อ เช่น
 * "ไม่เอาหมูนะ", "ขออีก 2") จึงใช้ของข้อความก่อนหน้า; ข้อความใหม่ที่ขัดกับเก่าให้ใช้ข้อความใหม่
 */
public class ConditionParser {

    public static final String MAX_NOTICE_TEMPLATE = "แนะนำได้สูงสุดครั้งละ %d เมนู";
    public static final String MAX_PER_MEAL_NOTICE_TEMPLATE = "แนะนำได้สูงสุดมื้อละ %d เมนู";
    private static final Pattern CLAUSE_END = Pattern.compile("[\\s,.;:!?…()\\[\\]\"'“”]");
    private static final String DELIM = "\\s,.;:!?…()\\[\\]\"'“”/";

    /**
     * คำมื้อ 1 คำ: pattern (เว้นวรรคแทรกได้ / ยืนเดี่ยว) → key มื้อ;
     * ignoreRepeated = คำใน meal-repeat-ignore-words — ถ้ามี ๆ ต่อท้ายไม่นับเป็นมื้อ ("เย็นๆ")
     */
    private record MealPattern(Pattern pattern, List<String> meals, int length, boolean ignoreRepeated) {
    }
    private static final int NEGATION_WINDOW = 24;

    private final AiRecommendProperties p;
    private final List<String> vocabulary;              // วัตถุดิบ/เมนู เรียงยาว → สั้น
    private final List<Map.Entry<String, String>> prefWords;   // คำ → key เรียงยาว → สั้น
    /** ประเภทย่อยของความชอบ + กฎคำในข้อความ (words หลังลบ except) */
    private final List<Map.Entry<AiRecommendProperties.PreferenceSubtype, TextRule>> subtypeRules;
    private final List<String> negations;
    private final List<String> suffixes;                // negation-suffixes ยาว → สั้น
    private final List<Map.Entry<String, String>> categoryWords;   // คำ → key (ขอประเภทนั้น) เรียงยาว → สั้น
    private final List<Map.Entry<String, String>> allowWords;      // คำ → key (ปลดล็อกอย่างเดียว)
    private final Pattern countPattern;
    private final Pattern continuePattern;
    private final Map<String, Integer> numberWords = new HashMap<>();
    private final List<MealPattern> mealPatterns;        // ยาวก่อน — "กลางคืน" ก่อน "กลาง", "มื้อเช้า" ก่อน "เช้า"
    private final List<MealPattern> allDayPatterns;
    private final List<Pattern> timingPhrases;          // timing-phrase-patterns
    private final AllergenMatcher allergens;            // null = ไม่แปลง "แพ้X" เป็นอาหารที่แพ้ (ตัดแค่คำ)
    private final Map<String, List<Pattern>> dietPatterns = new LinkedHashMap<>();

    public ConditionParser(AiRecommendProperties p, Collection<String> extraVocabulary) {
        this(p, extraVocabulary, null);
    }

    public ConditionParser(AiRecommendProperties p, Collection<String> extraVocabulary, AllergenMatcher allergens) {
        this.p = p;
        this.allergens = allergens;
        p.diets().forEach(d -> dietPatterns.put(d.key(), d.patterns().stream().map(Pattern::compile).toList()));
        this.timingPhrases = p.timingPhrasePatterns().stream().map(Pattern::compile).toList();
        Set<String> repeatIgnore = new HashSet<>();
        p.mealRepeatIgnoreWords().forEach(w -> repeatIgnore.add(norm(w).replace(" ", "")));
        List<MealPattern> mp = new ArrayList<>();
        p.mealTimes().forEach((key, mt) -> mt.words().forEach(w -> mp.add(spaced(w, List.of(key), repeatIgnore))));
        p.mealStandaloneWords().forEach(sw -> mp.add(new MealPattern(Pattern.compile(
                "(?<![^" + DELIM + "])" + Pattern.quote(norm(sw.word())) + "(?![^" + DELIM + "])"), List.of(sw.meal()),
                sw.word().length(), repeatIgnore.contains(norm(sw.word())))));
        mp.sort(Comparator.comparingInt(MealPattern::length).reversed());
        this.mealPatterns = mp;
        this.allDayPatterns = p.mealAllDayWords().stream().map(w -> spaced(w, p.mealAllDay(), Set.of()))
                .sorted(Comparator.comparingInt(MealPattern::length).reversed()).toList();
        Set<String> vocab = new LinkedHashSet<>(p.includeWords());
        vocab.addAll(extraVocabulary);
        this.vocabulary = vocab.stream().filter(w -> !w.isBlank()).sorted(byLengthDesc()).toList();
        List<Map.Entry<String, String>> pw = new ArrayList<>();
        p.preferenceWords().forEach((key, words) -> words.forEach(w -> pw.add(Map.entry(w, key))));
        pw.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> -e.getKey().length()));
        this.prefWords = pw;
        this.subtypeRules = p.preferenceSubtypes().stream()
                .map(st -> Map.entry(st, new TextRule(st.words(), List.of(), st.except()))).toList();
        this.negations = p.negationPrefixes().stream().sorted(byLengthDesc()).toList();
        this.suffixes = p.negationSuffixes().stream().sorted(byLengthDesc()).toList();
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
        Parsed cur = parseOne(prepare(message));
        Set<String> prefs = new LinkedHashSet<>(), incl = new LinkedHashSet<>(), excl = new LinkedHashSet<>(),
                exclPref = new LinkedHashSet<>(), cats = new LinkedHashSet<>(), allowed = new LinkedHashSet<>(),
                allergenKeys = new LinkedHashSet<>(cur.allergenKeys), diets = new LinkedHashSet<>(cur.diets),
                subtypes = new LinkedHashSet<>();
        List<String> meals = List.of();
        boolean anyFood = cur.food;
        for (String prev : previousUserMessages == null ? List.<String>of() : previousUserMessages) {
            Parsed h = parseOne(prepare(prev));
            anyFood |= h.food;
            allergenKeys.addAll(h.allergenKeys);   // แพ้แล้วแพ้ตลอดบทสนทนา (ไม่ถูกล้างด้วยเงื่อนไขบวกใหม่)
            diets.addAll(h.diets);
            apply(h, prefs, incl, excl, exclPref, cats, allowed);
            subtypes.addAll(h.subtypes);
            if (!h.meals.isEmpty()) meals = h.meals;
        }
        if (cur.hasPositive()) {   // ข้อความใหม่มีเงื่อนไขบวก → ใช้ของใหม่แทน
            subtypes.clear();
            prefs.clear();
            incl.clear();
            cats.clear();
            allowed.clear();
            meals = List.of();
        }
        apply(cur, prefs, incl, excl, exclPref, cats, allowed);
        subtypes.addAll(cur.subtypes);
        // ประเภทย่อยใช้ได้เมื่อความชอบหลักยังเป็นสิ่งที่ขอ ("แกง" แล้ว "ไม่เอาแกง" → ไม่มี soup_curry → ทิ้ง)
        subtypes.removeIf(k -> p.preferenceSubtypes().stream().noneMatch(st -> st.key().equals(k) && prefs.contains(st.preference())));
        if (!cur.meals.isEmpty()) meals = cur.meals;

        List<String> notices = new ArrayList<>(cur.allergyNotices);
        int count = cur.count == null ? (cur.broad ? p.broadCount() : p.defaultCount()) : cur.count;
        if (count <= 0) count = p.defaultCount();
        // หลายมื้อ → จำนวนต่อมื้อ (สูงสุด max-count-per-meal); มื้อเดียว/ไม่ระบุ → จำนวนรวมเหมือนเดิม
        int max = meals.size() > 1 ? p.maxCountPerMeal() : p.maxCount();
        if (count > max) {
            count = max;
            notices.add(String.format(meals.size() > 1 ? MAX_PER_MEAL_NOTICE_TEMPLATE : MAX_NOTICE_TEMPLATE, max));
        }
        boolean food = cur.food || (anyFood && cur.continuation) || cur.hasPositive() || !cur.excl.isEmpty()
                || !cur.exclPref.isEmpty() || !cur.allergenKeys.isEmpty() || !cur.diets.isEmpty() || cur.count != null || cur.broad;
        return new Conditions(Set.copyOf(prefs), Set.copyOf(incl), Set.copyOf(excl), Set.copyOf(exclPref), null, count,
                List.copyOf(cur.unsupported), food, List.copyOf(notices), Set.copyOf(cats), Set.copyOf(allowed),
                List.copyOf(meals), Set.copyOf(allergenKeys), Set.copyOf(diets), Set.copyOf(subtypes));
    }

    // ---------------- one message ----------------

    private static final class Parsed {
        Integer count;
        boolean broad;
        boolean continuation;
        final Set<String> prefs = new LinkedHashSet<>(), incl = new LinkedHashSet<>(), excl = new LinkedHashSet<>(),
                exclPref = new LinkedHashSet<>(), cats = new LinkedHashSet<>(), allowed = new LinkedHashSet<>(),
                exclCats = new LinkedHashSet<>(), allergenKeys = new LinkedHashSet<>(), diets = new LinkedHashSet<>(),
                subtypes = new LinkedHashSet<>();
        List<String> meals = List.of();
        final List<String> unsupported = new ArrayList<>(), allergyNotices = new ArrayList<>();
        boolean food;

        boolean hasPositive() {
            return !prefs.isEmpty() || !incl.isEmpty() || !meals.isEmpty() || !cats.isEmpty();
        }
    }

    Parsed parseOne(String text) {
        Parsed r = new Parsed();
        StringBuilder t = new StringBuilder(text);

        // สิ่งที่ทำไม่ได้ (ตรวจก่อนลบส่วนใดๆ)
        p.unsupported().forEach((key, u) -> {
            if (u.matches(text)) r.unsupported.add(key);
        });

        // มังสวิรัติ / เจ (ข้อความเต็ม — "ไม่กินเนื้อสัตว์" เป็นคำของ diet แม้มีคำปฏิเสธ)
        for (var d : p.diets()) {
            if (d.words().stream().anyMatch(w -> text.contains(norm(w)))
                    || dietPatterns.getOrDefault(d.key(), List.of()).stream().anyMatch(x -> x.matcher(text).find())) {
                r.diets.add(d.key());
            }
        }

        // วลีบอกเวลา ("หลังข้าว", "ก่อนกินข้าว", "หลังอาหาร") ไม่ใช่สิ่งที่อยากกิน → ลบออกก่อนหาเงื่อนไข
        for (Pattern tp : timingPhrases) {
            Matcher m = tp.matcher(t);
            List<int[]> spans = new ArrayList<>();
            while (m.find()) spans.add(new int[]{m.start(), m.end()});
            spans.forEach(s -> blank(t, s[0], s[1]));
        }

        // ทั้งวัน/ทุกมื้อ/ครบ 3 มื้อ (ก่อนจำนวน — "3 มื้อ" ไม่ใช่จำนวนเมนู)
        TreeMap<Integer, List<String>> mealAt = new TreeMap<>();
        findMeals(t, allDayPatterns, mealAt);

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

        // คำปฏิเสธท้ายวลี ("กินเผ็ดไม่ได้") → ข้อห้ามของคำก่อนหน้า; ทำก่อน prefix — คำว่า "ไม่" ในนั้นถูกลบแล้ว
        for (String suf : suffixes) {
            int from = 0, at;
            while ((at = t.indexOf(suf, from)) >= 0) {
                int after = at + suf.length();
                if (!atClauseEnd(t, after)) {   // "ไม่ได้กินหมูมานาน" ไม่ใช่คำปฏิเสธท้ายวลี
                    from = after;
                    continue;
                }
                int start = Math.max(0, at - NEGATION_WINDOW);
                for (int i = at - 1; i >= start; i--) {
                    if (CLAUSE_END.matcher(String.valueOf(t.charAt(i))).matches()) {
                        start = i + 1;
                        break;
                    }
                }
                // ไม่มีอะไรให้ปฏิเสธข้างหน้า ("ไม่ได้อยากกินหมู") → ไม่ใช่คำปฏิเสธท้ายวลี ปล่อยให้ prefix ตรวจต่อ
                if (excludeIn(t.substring(start, at), r)) blank(t, start, after);
                from = after;
            }
        }

        // คำปฏิเสธ → ข้อห้าม แล้วลบช่วงนั้น
        for (String neg : negations) {
            int from = 0, at;
            while ((at = t.indexOf(neg, from)) >= 0) {
                if (notAfterBlocked(t, at, neg) || notBeforeBlocked(t, at, neg)) {   // "ไม่เบื่อ", "ไม่แพ้" ไม่ใช่ข้อห้าม
                    from = at + neg.length();
                    continue;
                }
                int start = at + neg.length();
                int s = start;
                while (s < t.length() && t.charAt(s) == ' ') s++;
                int end = Math.min(t.length(), s + NEGATION_WINDOW);
                Matcher e = CLAUSE_END.matcher(t).region(s, end);
                if (e.find()) end = e.start();
                String clause = t.substring(s, end);
                boolean found = false;
                if (allergens != null && p.allergyNegations().contains(neg)) {   // "แพ้กุ้ง" → shrimp (+ กะปิ ฯลฯ ตาม allergens.yml)
                    AllergenMatcher.ChatAllergens ca = allergens.chatKeys(clause);
                    if (!ca.isEmpty()) {
                        r.allergenKeys.addAll(ca.keys());
                        ca.notices().stream().filter(n -> !r.allergyNotices.contains(n)).forEach(r.allergyNotices::add);
                        found = true;
                    }
                }
                found |= excludeIn(clause, r);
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
        // มื้อ: ทุกมื้อตามลำดับที่พิมพ์ (ไม่หยุดที่มื้อแรก)
        findMeals(t, mealPatterns, mealAt);
        Set<String> meals = new LinkedHashSet<>();
        mealAt.values().forEach(meals::addAll);
        r.meals = List.copyOf(meals);
        // ประเภทย่อยของความชอบ ("แกง" ไม่ใช่ "ต้ม") — ตรวจจากข้อความส่วนที่ไม่ถูกปฏิเสธ ก่อนลบคำของความชอบ
        String positive = t.toString();
        for (var st : subtypeRules) {
            if (st.getValue().hits(positive) && st.getKey().unlessWords().stream().noneMatch(w -> positive.contains(norm(w)))) {
                r.subtypes.add(st.getKey().key());
            }
        }
        for (Map.Entry<String, String> pw : prefWords) {
            int i = t.indexOf(pw.getKey());
            if (i >= 0) {
                r.prefs.add(pw.getValue());
                blank(t, i, i + pw.getKey().length());
            }
        }
        // ข้อความเดียวกันทั้งขอและไม่เอาสิ่งเดียวกัน ("ไม่เผ็ด … กินเผ็ดไม่ได้") → ข้อห้ามชนะ (ข้ามข้อความ apply() ทำอยู่แล้ว)
        r.prefs.removeAll(r.exclPref);
        r.incl.removeAll(r.excl);
        r.food = r.hasPositive() || !r.excl.isEmpty() || !r.exclPref.isEmpty() || !r.allergenKeys.isEmpty() || !r.diets.isEmpty()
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

    /** คำปฏิเสธที่ตำแหน่ง at มีคำใน negation-not-after อยู่หน้า (ข้ามเว้นวรรค) — ไม่นับเป็นข้อห้าม */
    private boolean notAfterBlocked(StringBuilder t, int at, String neg) {
        String before = t.substring(0, at).stripTrailing();
        for (var n : p.negationNotAfter()) {
            if (n.prefix().equals(neg) && n.words().stream().anyMatch(before::endsWith)) return true;
        }
        return false;
    }

    /** วลีในขอบเขตของคำปฏิเสธ → ข้อห้าม (วัตถุดิบ/เมนู, ความชอบ, ประเภทเมนู) — เจออย่างน้อย 1 อย่าง = true */
    private boolean excludeIn(String clause, Parsed r) {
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
        for (Map.Entry<String, String> aw : allowWords) {   // "ไม่เอาไอติม" → ไม่ปลดล็อก
            if (rest.contains(aw.getKey())) {
                r.exclCats.add(aw.getValue());
                rest = rest.replace(aw.getKey(), " ");
                found = true;
            }
        }
        return found;
    }

    /** ตำแหน่ง i เป็นท้ายวลี: จบข้อความ / เว้นวรรค / เครื่องหมาย หรือขึ้นต้นด้วยคำใน negation-suffix-ends (ครับ นะ เลย ขอ …) */
    private boolean atClauseEnd(StringBuilder t, int i) {
        if (i >= t.length() || CLAUSE_END.matcher(String.valueOf(t.charAt(i))).matches()) return true;
        String after = t.substring(i);
        return p.negationSuffixEnds().stream().anyMatch(after::startsWith);
    }

    /** คำปฏิเสธที่ตำแหน่ง at ตามด้วยคำใน negation-not-before (ข้ามเว้นวรรค) — ไม่นับ ("ไม่" ใน "ไม่แพ้กุ้ง") */
    private boolean notBeforeBlocked(StringBuilder t, int at, String neg) {
        String after = t.substring(at + neg.length()).stripLeading();
        for (var n : p.negationNotBefore()) {
            if (n.prefix().equals(neg) && n.words().stream().anyMatch(after::startsWith)) return true;
        }
        return false;
    }

    /** หา pattern มื้อทั้งหมดใน t (ยาวก่อน) → จดตำแหน่ง แล้วลบช่วงนั้นออก */
    private static void findMeals(StringBuilder t, List<MealPattern> patterns, TreeMap<Integer, List<String>> out) {
        for (MealPattern mp : patterns) {
            Matcher m = mp.pattern().matcher(t);
            List<int[]> spans = new ArrayList<>();
            while (m.find()) spans.add(new int[]{m.start(), m.end()});
            for (int[] s : spans) {
                // คำใน meal-repeat-ignore-words ที่มี ๆ ต่อท้าย ("เครื่องดื่มเย็นๆ") → ไม่นับ (ลบช่วงนั้นทิ้ง กันคำสั้นกว่ามาจับซ้ำ)
                if (!(mp.ignoreRepeated() && repeated(t, s[1]))) out.merge(s[0], mp.meals(), (a, b) -> { List<String> x = new ArrayList<>(a); x.addAll(b); return x; });
                blank(t, s[0], s[1]);
            }
        }
    }

    /** ตำแหน่ง end ตามด้วย "ๆ" (มีเว้นวรรคคั่นได้) */
    private static boolean repeated(StringBuilder t, int end) {
        int i = end;
        while (i < t.length() && t.charAt(i) == ' ') i++;
        return i < t.length() && t.charAt(i) == 'ๆ';
    }

    /** คำมื้อที่มีเว้นวรรคแทรกได้: "กลางวัน" ตรงกับ "กลาง วัน" */
    private static MealPattern spaced(String word, List<String> meals, Set<String> repeatIgnore) {
        String w = norm(word).replace(" ", "");
        StringBuilder re = new StringBuilder();
        w.codePoints().forEach(cp -> {
            if (!re.isEmpty()) re.append("\\s*");
            re.append(Pattern.quote(new String(Character.toChars(cp))));
        });
        return new MealPattern(Pattern.compile(re.toString()), meals, w.length(), repeatIgnore.contains(w));
    }

    /** norm + แก้คำสะกดผิดที่พบบ่อย (typo-fixes) */
    String prepare(String s) {
        String t = norm(s);
        for (var f : p.typoFixes()) t = t.replace(norm(f.from()), norm(f.to()));
        return t;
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
