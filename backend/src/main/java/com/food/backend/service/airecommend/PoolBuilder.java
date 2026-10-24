package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.config.AiRecommendProperties.MenuCategory;
import com.food.backend.domain.preference.FoodPreference;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import com.food.backend.service.recipe.TextRule;

import java.util.*;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

/**
 * คัดกลุ่มเมนูที่ "ใกล้เคียงพอ" กับเงื่อนไข (ยังไม่ตัดเมนูที่เคยแนะนำ — ทำใน {@link RotationPicker}):
 * <ul>
 *   <li>ข้อห้ามเด็ดขาด (ไม่ผ่อนเด็ดขาด): คำที่ไม่เอา, ความชอบที่ไม่เอา, สิ่งที่แพ้ (โปรไฟล์), ประเภทเมนูที่ไม่ได้ปลดล็อก
 *       (เครื่องดื่ม ซอส ขนมขบเคี้ยว ... — menu-categories) — เมนูไม่มีรูป/ซ่อน ถูกตัดตั้งแต่ {@link MenuIndex}</li>
 *   <li>วัตถุดิบ/เมนูที่พูดถึงมี 2 ระดับ: ตรงมาก (ชื่อสั้น / tag / วัตถุดิบหลัก) และตรงน้อย (วัตถุดิบรอง / ชื่อยาว);
 *       คำที่เป็นส่วนของวัตถุดิบอื่น (include-exceptions เช่น เมล็ดฟักทอง) ไม่นับ.
 *       มีเมนูตรงมาก >= strong-match-min (ชื่อไม่ซ้ำ) → ใช้เฉพาะกลุ่มตรงมาก</li>
 *   <li>คะแนน = ความชอบที่ตรง + วัตถุดิบ/เมนูที่ตรง (ตามระดับ) + ประเภทที่ขอ + มื้อ + โปรไฟล์ความชอบ (น้ำหนักเบา)</li>
 *   <li>ใกล้เคียงพอ = ตรงเงื่อนไขหลักอย่างน้อย 1 ข้อ และคะแนน >= ratio × คะแนนสูงสุด; ไม่มีเงื่อนไข = ทุกเมนูที่ผ่านข้อห้าม</li>
 *   <li>ประเภทย่อยที่ขอ (preference-subtypes เช่น "แกง") → คัดจากเมนูที่ตรงประเภทย่อยก่อน ด้วยเงื่อนไขเดิมทั้งหมด (ไม่ผ่อน);
 *       ไม่มีเลย → ใช้ทั้งความชอบ (รวมต้ม) + fallback-notice</li>
 *   <li>ว่าง → ผ่อนเงื่อนไขบวกทีละข้อ (มื้อ → วัตถุดิบ → ความชอบ) พร้อม notice; ว่างจริง → pool ว่าง</li>
 * </ul>
 */
public class PoolBuilder {

    /** @param strongOnly pool ถูกจำกัดเฉพาะเมนูที่ตรงมาก */
    public record Pool(List<UUID> ids, List<String> notices, Conditions effective, boolean strongOnly) {
    }

    enum Level { NONE, MINOR, STRONG }

    private record Category(String key, Set<String> tags, List<Pattern> names, List<Pattern> titles, Set<String> releases) {
    }

    private final AiRecommendProperties p;
    private final Map<String, List<String>> exceptions = new HashMap<>();
    private final Map<String, List<String>> prefNameExceptions = new HashMap<>();
    private final Map<String, List<Pattern>> mealKeepPatterns = new java.util.concurrent.ConcurrentHashMap<>();
    private final List<Category> categories;
    private final Map<String, Set<String>> releases = new HashMap<>();
    /** diet key → กฎวัตถุดิบที่ห้าม (ของตัวเอง + includes) */
    private final Map<String, List<TextRule>> dietRules = new HashMap<>();
    private final Map<String, String> dietLabels = new HashMap<>();
    /** diet key → ชื่อเมนูสั้นที่ตัด (ของตัวเอง + includes) */
    private final Map<String, List<String>> dietNames = new HashMap<>();
    /** ประเภทย่อย key → (config, กฎชื่อเมนูสั้น) */
    private final Map<String, Map.Entry<AiRecommendProperties.PreferenceSubtype, TextRule>> subtypes = new LinkedHashMap<>();

    public PoolBuilder(AiRecommendProperties p) {
        this.p = p;
        p.includeExceptions().forEach(e -> exceptions.computeIfAbsent(lower(e.word()), k -> new ArrayList<>())
                .addAll(e.except().stream().map(PoolBuilder::lower).sorted(Comparator.comparingInt(String::length).reversed()).toList()));
        this.categories = p.menuCategories().stream().map(PoolBuilder::compile).toList();
        p.preferenceNameExceptions().forEach(e -> prefNameExceptions.computeIfAbsent(e.key(), k -> new ArrayList<>())
                .addAll(e.except().stream().map(PoolBuilder::lower).sorted(Comparator.comparingInt(String::length).reversed()).toList()));
        categories.stream().filter(cat -> !cat.releases().isEmpty()).forEach(cat -> releases.put(cat.key(), cat.releases()));
        p.preferenceSubtypes().forEach(st -> subtypes.put(st.key(), Map.entry(st, new TextRule(st.nameWords(), List.of(), st.except()))));
        Map<String, AiRecommendProperties.Diet> diets = new HashMap<>();
        p.diets().forEach(d -> diets.put(d.key(), d));
        p.diets().forEach(d -> {
            dietLabels.put(d.key(), d.label());
            List<TextRule> rules = new ArrayList<>();
            rules.add(new TextRule(d.excludeWords(), List.of(), d.except()));
            d.includes().stream().map(diets::get).filter(Objects::nonNull)
                    .forEach(i -> rules.add(new TextRule(i.excludeWords(), List.of(), i.except())));
            dietRules.put(d.key(), List.copyOf(rules));
            List<String> names = new ArrayList<>(d.excludeNames());
            d.includes().stream().map(diets::get).filter(Objects::nonNull).forEach(i -> names.addAll(i.excludeNames()));
            dietNames.put(d.key(), names.stream().map(TextRule::norm).filter(x -> !x.isEmpty()).toList());
        });
    }

    public Pool build(Collection<Menu> menus, Conditions c, Collection<String> allergies,
                      ToDoubleFunction<Menu> profileScore) {
        return build(menus, c, allergies, profileScore, false);
    }

    /**
     * @param strictMeal มื้อเป็นเงื่อนไขบังคับ (คำขอหลายมื้อ): ทุกเมนูต้องตรง tag ของมื้อนั้น และไม่ผ่อนเรื่องมื้อ
     *                   — หาไม่ได้ = pool ว่าง (มื้อนั้น "ไม่พบ") แทนการเอาเมนูมื้ออื่นมาเติม
     */
    public Pool build(Collection<Menu> menus, Conditions c, Collection<String> allergies,
                      ToDoubleFunction<Menu> profileScore, boolean strictMeal) {
        boolean strict = strictMeal && c.mealTime() != null && p.mealTimes().containsKey(c.mealTime());
        List<Menu> allowed = menus.stream().filter(m -> !forbidden(m, c, allergies))
                .filter(m -> !strict || inMeal(m, c.mealTime())).toList();
        List<String> notices = new ArrayList<>();
        // diet: แจ้งเสมอว่าข้อมูลวัตถุดิบอาจไม่ครบ (ผงปรุงรส/น้ำซุปไม่ได้ห้าม) + เมนูเหลือน้อย → ผลอาจซ้ำ/ไม่ตรงทุกเงื่อนไข
        if (!c.diets().isEmpty()) {
            if (allowed.size() < p.dietFewMenus() && !p.dietFewNotice().isBlank()) {
                c.diets().stream().map(dietLabels::get).filter(Objects::nonNull).sorted()
                        .forEach(l -> notices.add(String.format(p.dietFewNotice(), l)));
            }
            if (!p.dietDataNotice().isBlank()) notices.add(p.dietDataNotice());
        }
        // ประเภทย่อย: ลองเฉพาะเมนูที่ตรงก่อน (เงื่อนไขเดิม) — ไม่มี → ใช้ทั้งความชอบ + แจ้ง
        List<Map.Entry<AiRecommendProperties.PreferenceSubtype, TextRule>> wanted = c.subtypes().stream().sorted()
                .map(subtypes::get).filter(Objects::nonNull).toList();
        if (!wanted.isEmpty()) {
            List<Menu> narrowed = allowed.stream().filter(m -> wanted.stream().allMatch(st -> isSubtype(m, st))).toList();
            List<Menu> cands = strongOnly(narrowed, c);
            List<UUID> pool = close(cands == null ? narrowed : cands, c, profileScore);
            if (!pool.isEmpty()) return new Pool(pool, notices, c, cands != null);
            wanted.forEach(st -> {
                if (!st.getKey().fallbackNotice().isBlank()) notices.add(st.getKey().fallbackNotice());
            });
        }
        Conditions cur = c;
        while (true) {
            List<Menu> cands = strongOnly(allowed, cur);
            List<UUID> pool = close(cands == null ? allowed : cands, cur, profileScore);
            if (!pool.isEmpty()) return new Pool(pool, notices, cur, cands != null);
            Conditions relaxed = relaxOne(cur, notices, strict);
            if (relaxed == null) return new Pool(List.of(), notices, cur, false);
            cur = relaxed;
        }
    }

    /** เมนูเป็นประเภทย่อยนั้น: ชื่อเมนูสั้นมีคำใน name-words (หลังลบ except) หรือมี tag ใน tags */
    private static boolean isSubtype(Menu m, Map.Entry<AiRecommendProperties.PreferenceSubtype, TextRule> st) {
        String name = TextRule.norm(m.shortName());
        if (!name.isEmpty() && st.getValue().hits(name)) return true;
        return !st.getKey().tags().isEmpty() && m.tags().stream().anyMatch(st.getKey().tags()::contains);
    }

    /** ข้อห้ามเด็ดขาด */
    public boolean forbidden(Menu m, Conditions c, Collection<String> allergies) {
        for (String w : c.excludeKeywords()) {
            String lw = w.toLowerCase(Locale.ROOT);
            // วัตถุดิบที่เป็นอาหาร หรือวัตถุดิบที่ชื่อขึ้นต้นด้วยคำนั้น ("ไม่ใส่น้ำปลา" → น้ำปลา; "ไม่กินปลา" ไม่ตัดเพราะน้ำปลา)
            if (m.foodText().contains(lw) || m.ingredients().stream().anyMatch(i -> i.toLowerCase(Locale.ROOT).startsWith(lw))) {
                return true;
            }
        }
        for (String a : allergies) if (!a.isBlank() && m.text().contains(a.strip().toLowerCase(Locale.ROOT))) return true;
        for (String key : c.excludePreferenceKeys()) if (matchesPreference(m, key)) return true;
        for (String d : c.diets()) if (violatesDiet(m, d)) return true;
        return lockedCategory(m, c);
    }

    /** เมนูขัดกับ diet: วัตถุดิบตัวใดตัวหนึ่ง หรือชื่อเมนูสั้น ตรงกฎที่ห้าม (ไม่ใช้ชื่อบทความ — "เนื้อละมุน" ในคำโปรยไม่ใช่เนื้อสัตว์) */
    public boolean violatesDiet(Menu m, String diet) {
        List<TextRule> rules = dietRules.getOrDefault(diet, List.of());
        if (rules.isEmpty()) return false;
        String name = TextRule.norm(m.shortName());
        if (dietNames.getOrDefault(diet, List.of()).stream().anyMatch(name::contains)) return true;
        for (TextRule r : rules) {
            if (!name.isEmpty() && r.hits(name)) return true;
            for (String ing : m.ingredients()) if (ing != null && r.hits(TextRule.norm(ing))) return true;
        }
        return false;
    }

    /** มีประเภทที่ยังล็อกอยู่ไหม — ประเภทที่มี releases ไม่ล็อกเอง แต่ถ้าปลดล็อกแล้วจะปลดประเภทใน releases ของเมนูนั้นด้วย */
    private boolean lockedCategory(Menu m, Conditions c) {
        Set<String> cats = categoriesOf(m);
        if (cats.isEmpty()) return false;
        Set<String> free = new HashSet<>(c.allowedCategories());
        for (String cat : cats) if (free.contains(cat)) free.addAll(releases.getOrDefault(cat, Set.of()));
        for (String cat : cats) if (!releases.containsKey(cat) && !free.contains(cat)) return true;
        return false;
    }

    /**
     * เมนูอยู่ในมื้อนี้ไหม: มี tag ของมื้อ และ (มี keep-tags หรือชื่อสั้นตรง keep-name-patterns หรือไม่มี exclude-tags).
     * keep ชนะ exclude-tags เท่านั้น — ข้อห้ามของผู้ใช้ (ไม่เอาหมู, ไม่เผ็ด, แพ้ ...) ตรวจใน {@link #forbidden} แยกต่างหาก
     */
    boolean inMeal(Menu m, String meal) {
        var mt = p.mealTimes().get(meal);
        if (mt == null || mt.tags().stream().noneMatch(m.tags()::contains)) return false;
        if (mt.keepTags().stream().anyMatch(m.tags()::contains)) return true;
        String name = m.shortName() == null ? "" : m.shortName();
        if (mealKeepPatterns.computeIfAbsent(meal, k -> mt.keepNamePatterns().stream().map(Pattern::compile).toList())
                .stream().anyMatch(x -> x.matcher(name).find())) return true;
        return mt.excludeTags().stream().noneMatch(m.tags()::contains);
    }

    /** ประเภทเมนู (key ใน menu-categories) ที่เมนูนี้เป็น */
    public Set<String> categoriesOf(Menu m) {
        Set<String> out = new LinkedHashSet<>();
        String name = lower(m.shortName()), title = lower(m.menuName());
        for (Category cat : categories) {
            if (m.tags().stream().anyMatch(cat.tags()::contains)
                    || cat.names().stream().anyMatch(x -> x.matcher(name).find())
                    || cat.titles().stream().anyMatch(x -> x.matcher(title).find())) {
                out.add(cat.key());
            }
        }
        return out;
    }

    /** ระดับความตรงของคำที่พูดถึงกับเมนู */
    Level includeLevel(Menu m, String word) {
        String w = lower(word);
        if (has(m.shortName(), w) || m.tags().stream().anyMatch(t -> has(t, w))) return Level.STRONG;
        List<String> ings = m.ingredients();
        boolean minor = false;
        for (int i = 0; i < ings.size(); i++) {
            if (has(ings.get(i), w)) {
                if (i < p.mainIngredientPositions()) return Level.STRONG;
                minor = true;
            }
        }
        return minor || has(m.menuName(), w) ? Level.MINOR : Level.NONE;
    }

    /** ตรงทุกคำที่พูดถึง (ระดับใดก็ได้) — ใช้ตรวจว่าเมนูที่ตรงกับที่ขอถูกตัดหมดเพราะอาหารที่แพ้หรือไม่ */
    boolean matchesAllIncludes(Menu m, Conditions c) {
        return m != null && !c.includeKeywords().isEmpty()
                && c.includeKeywords().stream().allMatch(w -> includeLevel(m, w) != Level.NONE);
    }

    /** ตรงอย่างน้อย 1 คำที่พูดถึง (เมนูใกล้เคียงตอนเมนูที่ตรงทุกคำถูกตัดเพราะอาหารที่แพ้) */
    boolean matchesAnyInclude(Menu m, Conditions c) {
        return m != null && c.includeKeywords().stream().anyMatch(w -> includeLevel(m, w) != Level.NONE);
    }

    /** text มีคำนั้น หลังลบคำยกเว้น (เช่น ฟักทอง ใน "เมล็ดฟักทอง" ไม่นับ) */
    private boolean has(String text, String w) {
        if (text == null) return false;
        String t = lower(text);
        if (!t.contains(w)) return false;
        for (String ex : exceptions.getOrDefault(w, List.of())) t = t.replace(ex, " ");
        return t.contains(w);
    }

    /** เมนูที่ตรงมากอย่างน้อย 1 คำ ถ้ามีพอ (ชื่อไม่ซ้ำ >= strong-match-min) — ไม่งั้น null */
    private List<Menu> strongOnly(List<Menu> allowed, Conditions c) {
        if (c.includeKeywords().isEmpty()) return null;
        List<Menu> strong = allowed.stream()
                .filter(m -> c.includeKeywords().stream().anyMatch(w -> includeLevel(m, w) == Level.STRONG)).toList();
        long names = strong.stream().map(m -> AiChatService.nameKey(m.shortName())).distinct().count();
        return names >= p.strongMatchMin() ? strong : null;
    }

    private List<UUID> close(List<Menu> allowed, Conditions c, ToDoubleFunction<Menu> profileScore) {
        if (!c.hasPositive()) return allowed.stream().map(Menu::id).toList();
        double maxProfile = allowed.stream().mapToDouble(profileScore).max().orElse(0);
        Map<UUID, Double> score = new LinkedHashMap<>();
        for (Menu m : allowed) {
            int main = 0;
            double s = 0;
            for (String key : c.preferenceKeys()) if (matchesPreference(m, key)) { main++; s += p.weightPreference(); }
            for (String w : c.includeKeywords()) {
                Level lv = includeLevel(m, w);
                if (lv == Level.NONE) continue;
                main++;
                s += lv == Level.STRONG ? p.weightInclude() : p.weightIncludeMinor();
            }
            if (!c.categories().isEmpty()) {
                Set<String> cats = categoriesOf(m);
                for (String cat : c.categories()) if (cats.contains(cat)) { main++; s += p.weightInclude(); }
            }
            if (c.mealTime() != null && inMeal(m, c.mealTime())) { main++; s += p.weightMealTime(); }
            if (main == 0) continue;
            if (maxProfile > 0) s += p.weightProfile() * Math.max(0, profileScore.applyAsDouble(m)) / maxProfile;
            score.put(m.id(), s);
        }
        double max = score.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        return score.entrySet().stream().filter(e -> e.getValue() >= p.poolMinScoreRatio() * max).map(Map.Entry::getKey).toList();
    }

    /**
     * เมนูเป็นความชอบนั้นไหม: tag ของความชอบ หรือ "ชื่อเมนูสั้น" มีคำใน preference-name-words
     * (ไม่ใช้ชื่อบทความเต็ม — คำโปรยอย่าง "เปรี้ยวหวาน", "หวานมัน", "แซ่บ" ไม่ได้บอกประเภทเมนู);
     * ชื่อที่อยู่ใน preference-name-exceptions (เช่น ขนมจีน สำหรับ sweet) ไม่นับ
     */
    boolean matchesPreference(Menu m, String key) {
        return FoodPreference.fromKey(key)
                .map(fp -> fp.tags().stream().anyMatch(m.tags()::contains) || nameMatchesPreference(m, key))
                .orElse(false);
    }

    private boolean nameMatchesPreference(Menu m, String key) {
        String name = lower(m.shortName());
        for (String ex : prefNameExceptions.getOrDefault(key, List.of())) name = name.replace(ex, " ");
        String n = name;
        return p.preferenceNameWords().getOrDefault(key, p.preferenceWords().getOrDefault(key, List.of())).stream()
                .anyMatch(w -> n.contains(lower(w)));
    }

    private Conditions relaxOne(Conditions c, List<String> notices, boolean strictMeal) {
        if (c.mealTime() != null && !strictMeal) {
            notices.add("ไม่พบเมนูสำหรับ" + p.mealTimes().get(c.mealTime()).label() + "ที่ตรงพอดี เลยเลือกเมนูใกล้เคียงให้");
            return with(c, c.preferenceKeys(), c.includeKeywords(), null);
        }
        String meal = strictMeal ? c.mealTime() : null;   // มื้อบังคับ → คงไว้ตอนผ่อนข้ออื่น
        int positives = c.preferenceKeys().size() + c.includeKeywords().size() + c.categories().size();
        if (positives <= 1) return null;   // เหลือเงื่อนไขเดียวแล้วยังว่าง → ไม่พบ
        if (!c.includeKeywords().isEmpty()) {
            String w = c.includeKeywords().stream().sorted().findFirst().orElseThrow();
            notices.add("ไม่พบเมนูที่มี \"" + w + "\" ตรงพอดี เลยเลือกเมนูใกล้เคียงให้");
            Set<String> rest = new LinkedHashSet<>(c.includeKeywords());
            rest.remove(w);
            return with(c, c.preferenceKeys(), rest, meal);
        }
        if (c.preferenceKeys().isEmpty()) return null;   // เหลือแต่ประเภทที่ขอ — ไม่ผ่อน
        String k = c.preferenceKeys().stream().sorted().findFirst().orElseThrow();
        notices.add("ไม่พบเมนูที่ตรงทุกความชอบ เลยเลือกเมนูใกล้เคียงให้");
        Set<String> rest = new LinkedHashSet<>(c.preferenceKeys());
        rest.remove(k);
        return with(c, rest, c.includeKeywords(), meal);
    }

    private static Conditions with(Conditions c, Set<String> prefs, Set<String> incl, String meal) {
        return new Conditions(Set.copyOf(prefs), Set.copyOf(incl), c.excludeKeywords(), c.excludePreferenceKeys(), meal,
                c.count(), c.unsupported(), c.foodRelated(), c.notices(), c.categories(), c.allowedCategories(),
                meal == null ? List.of() : List.of(meal), c.allergenKeys(), c.diets(), c.subtypes());
    }

    private static Category compile(MenuCategory mc) {
        return new Category(mc.key(), Set.copyOf(mc.tags()),
                mc.namePatterns().stream().map(x -> Pattern.compile(x, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)).toList(),
                mc.titlePatterns().stream().map(x -> Pattern.compile(x, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)).toList(),
                Set.copyOf(mc.releases()));
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
