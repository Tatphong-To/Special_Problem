package com.food.backend.service.airecommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.config.AiRecommendProperties;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.AiRecommendRepository;
import com.food.backend.repository.AiRecommendRepository.SubjectType;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.airecommend.AiAnswerWriter.Answer;
import com.food.backend.service.airecommend.AiAnswerWriter.ChatTurn;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * แชตแนะนำเมนูด้วย AI: rule-based แปลงเงื่อนไข → คัดกลุ่มเมนู → เลือกตามลำดับกันซ้ำ/วนรอบ → LLM เลือก + เขียนคำตอบ →
 * โค้ดตรวจ → บันทึกเมนูที่แสดงจริง. ตอบได้เสมอแม้ LLM ล่ม (fallback).
 * โควตา: ข้อความใหม่ 1 ครั้ง = 1 (login / guest + เพดาน IP); "ขอเมนูอื่น" ไม่นับ.
 * การเลือก + บันทึกของผู้ใช้คนเดียวกันทำทีละ request (lock ต่อผู้ใช้ — backend instance เดียว) → คำตอบที่ติดกันไม่ซ้ำ
 */
@Service
public class AiChatService {

    private static final Logger log = LoggerFactory.getLogger(AiChatService.class);
    public static final String LIMIT_CODE = "AI_CHAT_LIMIT";
    public static final String LIMIT_MESSAGE = "วันนี้ถามครบแล้ว กลับมาใหม่พรุ่งนี้นะ";
    static final String NO_MATCH_REPLY = "ยังไม่พบเมนูที่ตรงกับที่ขอเลย ลองเปลี่ยนหรือลดเงื่อนไขดูนะ";
    private static final java.util.regex.Pattern LATIN = java.util.regex.Pattern.compile("[A-Za-z]");
    private static final java.util.regex.Pattern THAI_CHAR = java.util.regex.Pattern.compile("[\u0E00-\u0E7F]");

    /** อักษรละตินเป็นส่วนใหญ่ (≥ 3 ตัว และมากกว่าอักษรไทย 2 เท่า) — "Can you recommend…" ใช่, "ขอเมนู KFC" ไม่ใช่ */
    static boolean mostlyLatin(String msg) {
        if (msg == null) return false;
        long latin = LATIN.matcher(msg).results().count();
        long thai = THAI_CHAR.matcher(msg).results().count();
        return latin >= 3 && latin > thai * 2;
    }
    /** ไม่พบเพราะอาหารที่แพ้ (ถ้าไม่ตัดจะเจอ) — %s = อาหารที่แพ้ที่เป็นสาเหตุ ไม่เกิน 3 รายการ */
    static final String ALLERGY_REASON = "เมนูที่ตรงกับที่ขอมี%sซึ่งคุณระบุว่าแพ้";
    static final String ALLERGY_REPLY = ALLERGY_REASON + " ลองบอกความต้องการแบบอื่นดูนะ";
    /** เหตุผล (template) + เมนูใกล้เคียงที่ปลอดภัย: อาหารที่แพ้, ชื่อเมนูสั้น ("ต้มยำปลา" / "A หรือ B") */
    static final String ALLERGY_ALTERNATIVE = ALLERGY_REASON + " ลอง%sแทนไหม";
    private static final int ALLERGY_CAUSES_MAX = 3;
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final int LOCK_STRIPES = 256;

    /** ผู้ถาม: login (userId) หรือ guest (anonId ใน cookie, anonKey = HMAC สำหรับเก็บประวัติ, ipHash) */
    /** guestAllergies = อาหารที่แพ้ที่ guest ส่งมากับคำขอ (ตรวจแล้ว, ไม่บันทึก) — login ใช้ค่าใน DB เสมอ */
    public record Subject(UUID userId, String anonId, String anonKey, String ipHash,
                          com.food.backend.service.allergy.Allergies guestAllergies) {
        public Subject(UUID userId, String anonId, String anonKey, String ipHash) {
            this(userId, anonId, anonKey, ipHash, com.food.backend.service.allergy.Allergies.NONE);
        }

        String lockKey() {
            return userId != null ? "u:" + userId : "g:" + anonKey;
        }
    }

    public record RecipeOut(UUID id, String displayName, String menuName, String imageUrl, String calories,
                            List<String> tags, boolean liked) {
    }

    /** คำขอหลายมื้อ: เมนูของแต่ละมื้อ (notFound = ไม่พบเมนูตามเงื่อนไข — ไม่เติมเมนูอื่นแทน) */
    public record MealGroup(String meal, String label, List<RecipeOut> recipes, boolean notFound) {
    }

    /** groups ว่าง = คำขอมื้อเดียว/ไม่ระบุมื้อ (แบบเดิม); recipes = ทุกเมนูรวมกัน (compatible กับ client เดิม) */
    public record Reply(String reply, List<String> notices, List<RecipeOut> recipes, int requestedCount,
                        List<String> unsupported, String conditionsToken, String source, boolean offTopic,
                        List<MealGroup> groups) {
    }

    private final AiRecommendProperties props;
    private final MenuIndex index;
    private final AiRecommendRepository repo;
    private final AiAnswerWriter writer;
    private final ConditionsToken tokens;
    private final PreferenceProfileService profiles;
    private final AllergyService allergies;
    private final UserRecipeLikeRepository likes;
    private final RecipePresentation presentation;
    private final TransactionTemplate tx;
    private final Random random;
    private final Clock clock;
    private final PoolBuilder poolBuilder;
    private final RotationPicker picker;
    private final RecommendableRecipes recommendable;

    /** โควตาที่แอดมินตั้ง (app_setting) — ไม่มี (เทสต์) = ค่าจาก ai-recommend-rules.yml */
    private com.food.backend.service.admin.AppSettings settings;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setSettings(com.food.backend.service.admin.AppSettings settings) {
        this.settings = settings;
    }

    private int userLimit() {
        return settings == null ? props.userDailyLimit() : settings.aiUserLimit();
    }

    private int guestLimit() {
        return settings == null ? props.guestDailyLimit() : settings.aiGuestLimit();
    }
    private final ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
    private volatile ConditionParser parser;

    public AiChatService(AiRecommendProperties props, MenuIndex index, AiRecommendRepository repo, AiAnswerWriter writer,
                         ConditionsToken tokens, PreferenceProfileService profiles, AllergyService allergies,
                         UserRecipeLikeRepository likes, RecipePresentation presentation, TransactionTemplate tx,
                         Random menuRandom, Clock clock, RecommendableRecipes recommendable) {
        this.props = props;
        this.index = index;
        this.repo = repo;
        this.writer = writer;
        this.tokens = tokens;
        this.profiles = profiles;
        this.allergies = allergies;
        this.likes = likes;
        this.presentation = presentation;
        this.tx = tx;
        this.random = menuRandom;
        this.clock = clock;
        this.recommendable = recommendable;
        this.poolBuilder = new PoolBuilder(props);
        this.picker = new RotationPicker(props.cooldownMax());
        for (int i = 0; i < LOCK_STRIPES; i++) locks[i] = new ReentrantLock();
    }

    public AiRecommendProperties props() {
        return props;
    }

    ConditionParser parser() {
        if (parser == null) parser = new ConditionParser(props, index.vocabulary(), allergies.matcher());
        return parser;
    }

    // ---------------- โควตา ----------------

    public int remaining(Subject s) {
        LocalDate day = today();
        if (s.userId() != null) return Math.max(0, userLimit() - repo.currentCount(SubjectType.USER, s.userId().toString(), day));
        int byId = guestLimit() - repo.currentCount(SubjectType.GUEST, s.anonId(), day);
        int byIp = props.ipDailyLimit() - repo.currentCount(SubjectType.IP, s.ipHash(), day);
        return Math.max(0, Math.min(byId, byIp));
    }

    public int limit(Subject s) {
        return s.userId() != null ? userLimit() : guestLimit();
    }

    private void consume(Subject s) {
        LocalDate day = today();
        long wait = Math.max(1, Duration.between(OffsetDateTime.now(clock), day.plusDays(1).atStartOfDay(ZONE)).toSeconds());
        tx.executeWithoutResult(st -> {
            boolean ok;
            if (s.userId() != null) {
                ok = repo.tryIncrement(SubjectType.USER, s.userId().toString(), day, userLimit()).isPresent();
            } else {
                ok = repo.tryIncrement(SubjectType.GUEST, s.anonId(), day, guestLimit()).isPresent()
                        && repo.tryIncrement(SubjectType.IP, s.ipHash(), day, props.ipDailyLimit()).isPresent();
            }
            if (!ok) {
                st.setRollbackOnly();
                throw new TooManyRequestsException(LIMIT_CODE, LIMIT_MESSAGE, wait);
            }
        });
    }

    // ---------------- แชต ----------------

    public Reply chat(Subject s, String message, List<ChatTurn> rawHistory, String mode, String token) {
        return chat(s, message, rawHistory, mode, token, null, List.of());
    }

    /**
     * @param meal       "ขอเมนูอื่น" ของมื้อเดียวในคำตอบหลายมื้อ (mode=more) — ต้องเป็นมื้อใน conditionsToken
     * @param excludeIds เมนูที่กำลังแสดงอยู่ในคำตอบนั้น (ทุกมื้อ) — ไม่เลือกซ้ำ (ใช้กับคำขอหลายมื้อเท่านั้น)
     */
    public Reply chat(Subject s, String message, List<ChatTurn> rawHistory, String mode, String token, String meal,
                      List<UUID> excludeIds) {
        long started = System.nanoTime();
        boolean more = "more".equals(mode);
        if (!more && !"new".equals(mode == null ? "new" : mode)) throw new FieldValidationException("mode", "mode ต้องเป็น new หรือ more");
        String msg = message == null ? "" : message.strip();
        if (!more && msg.isEmpty()) throw new FieldValidationException("message", "กรุณาพิมพ์ความต้องการ");
        if (msg.length() > props.messageMaxLength()) {
            throw new FieldValidationException("message", "พิมพ์ได้ไม่เกิน " + props.messageMaxLength() + " ตัวอักษร");
        }
        List<ChatTurn> history = trimHistory(rawHistory);

        Conditions parsed = more ? tokens.verify(token)
                : parser().parse(msg, history.stream().filter(t -> !"assistant".equals(t.role())).map(ChatTurn::text).toList());
        // ขอของหวาน/เครื่องดื่ม/ค็อกเทล (app.non-meal.exclude) → ตอบว่าแนะนำเฉพาะเมนูอาหาร (ไม่นับโควตา)
        if (recommendable.nonMealExcluded()
                && nonMealRequest(props.nonMealRequest(), recommendable.hiddenPreferences(), parsed)) {
            return nonMealReply(parsed, more, started);
        }
        Conditions visible = withoutHiddenPreferences(parsed);
        // ภาษาอังกฤษที่กฎภาษาไทยแปลงไม่ได้ → แนะนำกว้าง ๆ 1 เมนู + แจ้งว่ารองรับภาษาไทยเป็นหลัก (เดิม fallback = นอกเรื่อง 0 เมนู)
        Conditions c = !more && !visible.foodRelated() && mostlyLatin(msg) ? visible.broadFoodRequest(props.latinNotice()) : visible;
        // หลายมื้อ → เลือกแยกต่อมื้อ; "ขอเมนูอื่น" ของมื้อเดียว → เฉพาะมื้อนั้น
        List<String> perMeal = null;
        if (more && meal != null && !meal.isBlank()) {
            if (!c.meals().contains(meal)) throw new FieldValidationException("meal", "มื้อไม่ตรงกับคำขอเดิม");
            perMeal = List.of(meal);
        } else if (c.multiMeal()) {
            perMeal = c.meals();
        }
        if (!more) consume(s);

        ReentrantLock lock = locks[Math.floorMod(s.lockKey().hashCode(), LOCK_STRIPES)];
        lock.lock();
        try {
            if (perMeal != null) {
                return multiMeal(s, c, perMeal, excludeIds == null ? Set.of() : new HashSet<>(excludeIds), msg, history,
                        more, started);
            }
            Allowed allowed = allowedMenus(s, c);
            Collection<Menu> menus = allowed.menus();
            Map<String, Double> profile = s.userId() != null ? profiles.profileFor(s.userId()) : Map.of();
            PoolBuilder.Pool pool = poolBuilder.build(menus, c, List.of(),
                    m -> m.tags().stream().mapToDouble(t -> profile.getOrDefault(t, 0d)).sum());
            List<String> notices = new ArrayList<>(c.notices());
            notices.addAll(pool.notices());

            // ไม่พบเพราะอาหารที่แพ้: กองว่าง หรือ เมนูที่ตรงทุกคำที่ขอ (เช่น "ต้มยำกุ้ง") ถูกตัดหมด เหลือแค่เมนูใกล้เคียง
            Map<UUID, Menu> all = index.menus();
            List<String> causes = List.of();
            if (pool.ids().isEmpty()) {
                causes = allergyCauses(s, c, ms -> poolBuilder.build(ms, c, List.of(), m -> 0d).ids());
            } else if (pool.ids().stream().noneMatch(id -> poolBuilder.matchesAllIncludes(all.get(id), c))) {
                causes = allergyCauses(s, c, ms -> poolBuilder.build(ms, c, List.of(), m -> 0d).ids().stream()
                        .filter(id -> poolBuilder.matchesAllIncludes(all.get(id), c)).toList());
            }
            if (!causes.isEmpty()) {
                // เมนูใกล้เคียง = ในกอง (ผ่านอาหารที่แพ้ / ไม่เอา… / รายการซ่อนแล้ว) และตรงอย่างน้อย 1 คำที่ขอ
                List<UUID> near = pool.ids().stream().filter(id -> poolBuilder.matchesAnyInclude(all.get(id), c)).toList();
                if (!near.isEmpty()) return allergyAlternatives(s, c, near, causes, notices, pool.ids().size(), more, started);
            }
            if (pool.ids().isEmpty() || !causes.isEmpty()) {
                String reply = causes.isEmpty() ? NO_MATCH_REPLY : ALLERGY_REPLY.formatted(thaiList(causes));
                Answer a = new Answer(List.of(), writer.withUnsupported(reply, c), false,
                        "fallback", List.of(causes.isEmpty() ? "pool-empty" : "pool-empty-allergy"));
                return finish(s, c, a, notices, List.of(), pool.ids().size(), more, false, started);
            }
            List<RotationPicker.Shown> shown = repo.history(s.userId(), s.anonKey());
            // เมนูต่างสูตรแต่ชื่อเดียวกัน (เช่น "ซุปฟักทอง" 2 สูตร) นับเป็นจานเดียว — ผู้ใช้จะไม่เห็นชื่อซ้ำก่อนครบรอบ
            Dedup d = dedupeByName(pool.ids(), shown);
            RotationPicker.Selection sel = picker.pick(d.pool(), d.history(), c.count(), props.extraCandidates(), random);
            Map<UUID, Menu> byId = index.menus();
            List<Menu> candidates = sel.candidates().stream().map(byId::get).filter(Objects::nonNull).toList();
            Answer a = writer.write(more ? "ขอเมนูอื่น" : msg, history, pool.effective(), candidates, sel.mandatory(), sel.count(),
                    allowed.guard());
            if (!a.picks().isEmpty()) {
                notices.addAll(sel.notices());
                OffsetDateTime at = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
                tx.executeWithoutResult(st -> repo.record(s.userId(), s.anonKey(), a.picks(), at));
            }
            return finish(s, c, a, notices, a.picks(), pool.ids().size(), more, sel.rotated(), started);
        } finally {
            lock.unlock();
        }
    }

    private Reply finish(Subject s, Conditions c, Answer a, List<String> notices, List<UUID> picks, int poolSize,
                         boolean more, boolean rotated, long started) {
        List<RecipeOut> recipes = recipeOuts(s, picks);
        // log ไม่มีข้อความผู้ใช้: แค่ขนาด pool / จำนวน / key ของเงื่อนไข / เวลา / source
        log.info("ai-chat mode={} source={} meals={} pool={} requested={} shown={} prefs={} cats={} meal={} include={} exclude={} unsupported={} rotated={} rejected={} ms={}",
                more ? "more" : "new", a.source(), c.meals(), poolSize, c.count(), recipes.size(), new TreeSet<>(c.preferenceKeys()),
                new TreeSet<>(c.categories()),
                c.mealTime(), c.includeKeywords().size(), c.excludeKeywords().size() + c.excludePreferenceKeys().size(),
                c.unsupported(), rotated, a.rejected(), (System.nanoTime() - started) / 1_000_000);
        return new Reply(a.reply(), List.copyOf(new LinkedHashSet<>(notices)), recipes, c.count(), unsupportedLabels(c),
                tokens.sign(c), a.source(), a.offTopic(), List.of());
    }

    /**
     * คำขอหลายมื้อ (หรือ "ขอเมนูอื่น" ของมื้อเดียวในคำตอบนั้น): ต่อมื้อ → pool ที่มื้อเป็นเงื่อนไขบังคับ → ลำดับกันซ้ำ/วนรอบ
     * → โค้ดเลือกเมนูเอง (ไม่ซ้ำข้ามมื้อ และไม่ซ้ำกับเมนูที่กำลังแสดง) → LLM เขียนข้อความรวม (ตรวจ + template สำรอง)
     * → บันทึกทุกเมนูที่แสดง (เวลาเดียวกัน = คำตอบเดียว). มื้อที่หาไม่ได้ → notFound (ไม่เติมเมนูอื่น)
     */
    private Reply multiMeal(Subject s, Conditions c, List<String> meals, Set<UUID> showing, String msg,
                            List<ChatTurn> history, boolean more, long started) {
        Allowed allowed = allowedMenus(s, c);
        Collection<Menu> menus = allowed.menus();
        Map<UUID, Menu> byId = index.menus();
        Map<String, Double> profile = s.userId() != null ? profiles.profileFor(s.userId()) : Map.of();
        List<RotationPicker.Shown> shown = repo.history(s.userId(), s.anonKey());
        List<String> notices = new ArrayList<>(c.notices());
        Set<UUID> used = new HashSet<>(showing);
        Set<String> usedNames = new HashSet<>();
        showing.forEach(id -> { Menu m = byId.get(id); if (m != null) usedNames.add(nameKey(m.shortName())); });
        List<AiAnswerWriter.MealPick> picks = new ArrayList<>();
        List<String> perMealLog = new ArrayList<>();
        boolean rotated = false;
        for (String meal : meals) {
            Conditions cm = c.forMeal(meal);
            String label = props.mealTimes().containsKey(meal) ? props.mealTimes().get(meal).label() : meal;
            PoolBuilder.Pool pool = poolBuilder.build(menus, cm, List.of(),
                    m -> m.tags().stream().mapToDouble(t -> profile.getOrDefault(t, 0d)).sum(), true);
            notices.addAll(pool.notices());
            List<UUID> ids = pool.ids().stream().filter(id -> !used.contains(id))
                    .filter(id -> byId.get(id) == null || !usedNames.contains(nameKey(byId.get(id).shortName()))).toList();
            List<Menu> chosen = new ArrayList<>();
            if (!ids.isEmpty()) {
                Dedup d = dedupeByName(ids, shown);
                RotationPicker.Selection sel = picker.pick(d.pool(), d.history(), c.count(), 0, random);
                rotated |= sel.rotated();
                List<UUID> order = new ArrayList<>(sel.candidates().stream().filter(sel.mandatory()::contains).toList());
                sel.candidates().stream().filter(id -> !sel.mandatory().contains(id)).forEach(order::add);
                for (UUID id : order) {
                    if (chosen.size() >= sel.count()) break;
                    Menu m = byId.get(id);
                    if (m != null) chosen.add(m);
                }
                sel.notices().forEach(n -> notices.add(label + ": " + n));
            }
            chosen.forEach(m -> { used.add(m.id()); usedNames.add(nameKey(m.shortName())); });
            if (chosen.isEmpty()) notices.add("ไม่พบเมนูสำหรับ" + label + "ตามเงื่อนไข");
            picks.add(new AiAnswerWriter.MealPick(meal, label, List.copyOf(chosen)));
            perMealLog.add(meal + ":" + chosen.size() + "/" + c.count() + "(pool " + pool.ids().size() + ")");
        }
        List<String> causes = picks.stream().allMatch(AiAnswerWriter.MealPick::notFound)
                ? allergyCauses(s, c, all -> meals.stream()
                        .flatMap(meal -> poolBuilder.build(all, c.forMeal(meal), List.of(), m -> 0d, true).ids().stream()).toList())
                : List.of();
        String allergy = causes.isEmpty() ? null : ALLERGY_REPLY.formatted(thaiList(causes));
        Answer a = allergy != null
                ? new Answer(List.of(), writer.withUnsupported(allergy, c), false, "fallback", List.of("pool-empty-allergy"))
                : writer.writeMulti(more ? "ขอเมนูอื่น" : msg, history, c, picks, menus, allowed.guard());
        List<UUID> all = picks.stream().flatMap(p -> p.menus().stream()).map(Menu::id).toList();
        if (!all.isEmpty()) {
            OffsetDateTime at = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            tx.executeWithoutResult(st -> repo.record(s.userId(), s.anonKey(), all, at));
        }
        Map<UUID, RecipeOut> outs = new HashMap<>();
        recipeOuts(s, all).forEach(r -> outs.put(r.id(), r));
        List<MealGroup> groups = picks.stream().map(p -> new MealGroup(p.meal(), p.label(),
                p.menus().stream().map(m -> outs.get(m.id())).filter(Objects::nonNull).toList(), p.notFound())).toList();
        log.info("ai-chat mode={} source={} meals={} perMeal={} requested={}/meal shown={} prefs={} cats={} include={} exclude={} unsupported={} rotated={} rejected={} ms={}",
                more ? "more" : "new", a.source(), meals, perMealLog, c.count(), all.size(), new TreeSet<>(c.preferenceKeys()),
                new TreeSet<>(c.categories()), c.includeKeywords().size(), c.excludeKeywords().size() + c.excludePreferenceKeys().size(),
                c.unsupported(), rotated, a.rejected(), (System.nanoTime() - started) / 1_000_000);
        return new Reply(a.reply(), List.copyOf(new LinkedHashSet<>(notices)),
                groups.stream().flatMap(g -> g.recipes().stream()).toList(), c.count(), unsupportedLabels(c),
                tokens.sign(c), a.source(), false, groups);
    }

    /**
     * ขอเมนูที่ไม่ใช่มื้ออาหาร: ประเภทใน non-meal-request.categories / ปลดล็อก allowed ("ของหวาน", "เค้ก")
     * หรือขอแค่รสที่ซ่อน ("อยากกินหวานๆ" — ไม่มีวัตถุดิบ/มื้อ/ประเภทอื่น)
     */
    static boolean nonMealRequest(AiRecommendProperties.NonMealRequest rule, List<String> hidden, Conditions c) {
        if (c.categories().stream().anyMatch(rule.categories()::contains)) return true;
        if (c.allowedCategories().stream().anyMatch(rule.allowed()::contains)) return true;
        return !c.preferenceKeys().isEmpty() && hidden.containsAll(c.preferenceKeys())
                && c.includeKeywords().isEmpty() && c.meals().isEmpty() && c.categories().isEmpty();
    }

    /** รสที่ซ่อน (sweet) ไม่เป็นเงื่อนไขที่อยากได้ — "ผัดหวานๆ" = ผัด */
    private Conditions withoutHiddenPreferences(Conditions c) {
        List<String> hidden = recommendable.hiddenPreferences();
        if (hidden.isEmpty() || c.preferenceKeys().stream().noneMatch(hidden::contains)) return c;
        Set<String> prefs = new HashSet<>(c.preferenceKeys());
        hidden.forEach(prefs::remove);
        return new Conditions(Set.copyOf(prefs), c.includeKeywords(), c.excludeKeywords(), c.excludePreferenceKeys(),
                c.mealTime(), c.count(), c.unsupported(), c.foodRelated(), c.notices(), c.categories(), c.allowedCategories(),
                c.meals(), c.allergenKeys(), c.diets(), c.subtypes());
    }

    private Reply nonMealReply(Conditions c, boolean more, long started) {
        log.info("ai-chat mode={} source=non-meal cats={} prefs={} ms={}", more ? "more" : "new",
                new TreeSet<>(c.allowedCategories()), new TreeSet<>(c.preferenceKeys()), (System.nanoTime() - started) / 1_000_000);
        return new Reply(props.nonMealRequest().reply(), List.of(), List.of(), c.count(), unsupportedLabels(c),
                tokens.sign(c), "non-meal", false, List.of());
    }

    private List<RecipeOut> recipeOuts(Subject s, List<UUID> picks) {
        Map<UUID, Menu> byId = index.menus();
        Set<UUID> liked = new HashSet<>();
        if (s.userId() != null) {
            for (UUID id : picks) if (likes.existsLike(s.userId(), id)) liked.add(id);
        }
        return picks.stream().map(byId::get).filter(Objects::nonNull)
                .map(m -> new RecipeOut(m.id(), m.shortName(), m.menuName(), m.imageUrl(), null,
                        presentation.highlights(json(m.tags()), 3).stream().map(ch -> ch.label()).toList(), liked.contains(m.id())))
                .toList();
    }

    private List<String> unsupportedLabels(Conditions c) {
        return c.unsupported().stream()
                .map(k -> props.unsupported().containsKey(k) ? props.unsupported().get(k).label() : k).toList();
    }

    // ---------------- helpers ----------------

    record Dedup(List<UUID> pool, List<RotationPicker.Shown> history) {
    }

    /**
     * รวมเมนูที่ชื่อสั้นเหมือนกันเป็นตัวแทนเดียว: ตัวแทน = สูตรที่ยังไม่เคยแนะนำ (ถ้ามี) ไม่งั้นสูตรที่เห็นนานที่สุด;
     * ประวัติของทุกสูตรในกลุ่มถูกนับเป็นของตัวแทน
     */
    Dedup dedupeByName(List<UUID> poolIds, List<RotationPicker.Shown> shown) {
        Map<UUID, Menu> byId = index.menus();
        Map<UUID, OffsetDateTime> last = new HashMap<>();
        shown.forEach(x -> last.merge(x.recipeId(), x.at(), (a, b) -> a.isAfter(b) ? a : b));
        Map<String, List<UUID>> groups = new LinkedHashMap<>();
        for (UUID id : poolIds) {
            Menu m = byId.get(id);
            groups.computeIfAbsent(m == null ? id.toString() : nameKey(m.shortName()), k -> new ArrayList<>()).add(id);
        }
        Map<UUID, UUID> repOf = new HashMap<>();
        List<UUID> reps = new ArrayList<>();
        for (List<UUID> g : groups.values()) {
            UUID r = g.stream().filter(id -> !last.containsKey(id)).findFirst()
                    .orElseGet(() -> g.stream().min(Comparator.comparing(last::get)).orElseThrow());
            reps.add(r);
            g.forEach(id -> repOf.put(id, r));
        }
        List<RotationPicker.Shown> mapped = shown.stream()
                .map(x -> new RotationPicker.Shown(repOf.getOrDefault(x.recipeId(), x.recipeId()), x.at())).toList();
        return new Dedup(reps, mapped);
    }

    static String nameKey(String name) {
        return name == null ? "" : name.replaceAll("[\\s\"'“”‘’()]", "").toLowerCase(Locale.ROOT);
    }

    private List<ChatTurn> trimHistory(List<ChatTurn> raw) {
        if (raw == null) return List.of();
        List<ChatTurn> ok = raw.stream().filter(t -> t != null && t.text() != null && !t.text().isBlank())
                .map(t -> new ChatTurn("assistant".equals(t.role()) ? "assistant" : "user",
                        t.text().length() > props.messageMaxLength() ? t.text().substring(0, props.messageMaxLength()) : t.text()))
                .toList();
        return ok.size() <= props.historyMax() ? ok : ok.subList(ok.size() - props.historyMax(), ok.size());
    }

    /**
     * ไม่พบเมนูเพราะอาหารที่แพ้: สร้างกองเดิมจากเมนูทั้งหมด (ไม่ตัดอาหารที่แพ้) — มีเมนูที่ถูกตัด → อาหารที่แพ้ที่เป็นสาเหตุ
     * (ไม่เกิน 3 รายการ); ไม่ใช่สาเหตุ / ไม่ login / ไม่มีอาหารที่แพ้ → ว่าง (ใช้ข้อความ "ไม่พบ" เดิม)
     */
    private List<String> allergyCauses(Subject s, Conditions c, java.util.function.Function<Collection<Menu>, List<UUID>> pool) {
        var a = effectiveAllergies(s, c);
        Set<UUID> blocked = allergies.blockedMenus(a);
        if (blocked == null || blocked.isEmpty()) return List.of();
        List<UUID> hidden = pool.apply(index.menus().values()).stream().filter(blocked::contains).distinct().toList();
        return allergies.causes(a, hidden, ALLERGY_CAUSES_MAX);
    }

    /**
     * เมนูที่ตรงทุกคำถูกตัดเพราะอาหารที่แพ้ แต่มีเมนูใกล้เคียงที่ปลอดภัย → เลือกด้วยลำดับกันซ้ำ/วนรอบเดิม (โค้ดเลือก ไม่ผ่าน LLM)
     * แล้วตอบด้วย template: เหตุผล + "ลอง…แทนไหม" (LLM ไม่ได้แต่งเรื่องอาหารที่แพ้) และบันทึกเมนูที่แสดง
     */
    private Reply allergyAlternatives(Subject s, Conditions c, List<UUID> near, List<String> causes, List<String> notices,
                                      int poolSize, boolean more, long started) {
        Map<UUID, Menu> byId = index.menus();
        Dedup d = dedupeByName(near, repo.history(s.userId(), s.anonKey()));
        RotationPicker.Selection sel = picker.pick(d.pool(), d.history(), c.count(), 0, random);
        List<UUID> order = new ArrayList<>(sel.candidates().stream().filter(sel.mandatory()::contains).toList());
        sel.candidates().stream().filter(id -> !sel.mandatory().contains(id)).forEach(order::add);
        List<Menu> chosen = order.stream().map(byId::get).filter(Objects::nonNull).limit(sel.count()).toList();
        List<UUID> picks = chosen.stream().map(Menu::id).toList();
        String reply = ALLERGY_ALTERNATIVE.formatted(thaiList(causes), orList(chosen.stream().map(Menu::shortName).toList()));
        Answer a = new Answer(picks, writer.withUnsupported(reply, c), false, "template", List.of("allergy-alternative"));
        notices.addAll(sel.notices());
        OffsetDateTime at = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        tx.executeWithoutResult(st -> repo.record(s.userId(), s.anonKey(), picks, at));
        return finish(s, c, a, notices, picks, poolSize, more, sel.rotated(), started);
    }

    /** "ต้มยำปลา" / "A หรือ B" / "A, B หรือ C" */
    static String orList(List<String> items) {
        if (items.size() <= 1) return items.isEmpty() ? "" : items.get(0);
        return String.join(", ", items.subList(0, items.size() - 1)) + " หรือ" + items.get(items.size() - 1);
    }

    /** "กุ้ง" / "กุ้งและปู" / "กุ้ง, ปู และปลา" */
    static String thaiList(List<String> items) {
        if (items.size() <= 1) return items.isEmpty() ? "" : items.get(0);
        return String.join(", ", items.subList(0, items.size() - 1)) + (items.size() == 2 ? "และ" : " และ")
                + items.get(items.size() - 1);
    }

    /** เมนูที่ใช้ได้ + สิ่งที่คำตอบของ LLM ห้ามเอ่ยถึง (เมนู/วัตถุดิบที่แพ้) */
    private record Allowed(Collection<Menu> menus, AiAnswerWriter.AllergyGuard guard) {
    }

    /**
     * อาหารที่แพ้ที่ใช้กับคำขอนี้ = โปรไฟล์ (login) หรือค่าที่ guest ส่งมา + ที่พิมพ์ในแชต ("แพ้กุ้ง" — Conditions.allergenKeys)
     */
    private com.food.backend.service.allergy.Allergies effectiveAllergies(Subject s, Conditions c) {
        var a = allergies.effective(s.userId(), s.guestAllergies());
        return (a == null ? com.food.backend.service.allergy.Allergies.NONE : a).withKeys(c.allergenKeys());
    }

    /**
     * เมนูทั้งหมดที่ไม่มีอาหารที่แพ้ (allergens.yml — โปรไฟล์ + ที่พิมพ์ในแชต) — ตัดก่อนสร้างกอง จึงเป็นข้อห้ามเด็ดขาดทุกโหมด
     * (LLM เลือกได้แค่จากตัวเลือกในกองนี้; guard ใช้ตรวจว่าข้อความของ LLM ไม่เอ่ยเมนู/วัตถุดิบที่ถูกตัด)
     */
    private Allowed allowedMenus(Subject s, Conditions c) {
        var a = effectiveAllergies(s, c);
        Set<UUID> blocked = allergies.blockedMenus(a);
        Map<UUID, Menu> byId = index.menus();
        Collection<Menu> all = byId.values();
        if (blocked == null || blocked.isEmpty()) return new Allowed(all, AiAnswerWriter.AllergyGuard.NONE);
        var matcher = allergies.matcher();
        AiAnswerWriter.AllergyGuard guard = new AiAnswerWriter.AllergyGuard(
                blocked.stream().map(byId::get).filter(Objects::nonNull).toList(),
                matcher == null ? List.of() : matcher.items(a.keys()), a.custom());
        return new Allowed(all.stream().filter(m -> !blocked.contains(m.id())).toList(), guard);
    }

    private static JsonNode json(Set<String> tags) {
        var arr = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        tags.forEach(arr::add);
        return arr;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }
}
