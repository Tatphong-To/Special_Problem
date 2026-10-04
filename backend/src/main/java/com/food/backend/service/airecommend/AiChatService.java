package com.food.backend.service.airecommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.config.AiRecommendProperties;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.AiRecommendRepository;
import com.food.backend.repository.AiRecommendRepository.SubjectType;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.airecommend.AiAnswerWriter.Answer;
import com.food.backend.service.airecommend.AiAnswerWriter.ChatTurn;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecipePresentation;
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
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final int LOCK_STRIPES = 256;

    /** ผู้ถาม: login (userId) หรือ guest (anonId ใน cookie, anonKey = HMAC สำหรับเก็บประวัติ, ipHash) */
    public record Subject(UUID userId, String anonId, String anonKey, String ipHash) {
        String lockKey() {
            return userId != null ? "u:" + userId : "g:" + anonKey;
        }
    }

    public record RecipeOut(UUID id, String displayName, String menuName, String imageUrl, String calories,
                            List<String> tags, boolean liked) {
    }

    public record Reply(String reply, List<String> notices, List<RecipeOut> recipes, int requestedCount,
                        List<String> unsupported, String conditionsToken, String source, boolean offTopic) {
    }

    private final AiRecommendProperties props;
    private final MenuIndex index;
    private final AiRecommendRepository repo;
    private final AiAnswerWriter writer;
    private final ConditionsToken tokens;
    private final PreferenceProfileService profiles;
    private final UserRepository users;
    private final UserRecipeLikeRepository likes;
    private final RecipePresentation presentation;
    private final TransactionTemplate tx;
    private final Random random;
    private final Clock clock;
    private final PoolBuilder poolBuilder;
    private final RotationPicker picker;
    private final ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
    private volatile ConditionParser parser;

    public AiChatService(AiRecommendProperties props, MenuIndex index, AiRecommendRepository repo, AiAnswerWriter writer,
                         ConditionsToken tokens, PreferenceProfileService profiles, UserRepository users,
                         UserRecipeLikeRepository likes, RecipePresentation presentation, TransactionTemplate tx,
                         Random menuRandom, Clock clock) {
        this.props = props;
        this.index = index;
        this.repo = repo;
        this.writer = writer;
        this.tokens = tokens;
        this.profiles = profiles;
        this.users = users;
        this.likes = likes;
        this.presentation = presentation;
        this.tx = tx;
        this.random = menuRandom;
        this.clock = clock;
        this.poolBuilder = new PoolBuilder(props);
        this.picker = new RotationPicker(props.cooldownMax());
        for (int i = 0; i < LOCK_STRIPES; i++) locks[i] = new ReentrantLock();
    }

    public AiRecommendProperties props() {
        return props;
    }

    ConditionParser parser() {
        if (parser == null) parser = new ConditionParser(props, index.vocabulary());
        return parser;
    }

    // ---------------- โควตา ----------------

    public int remaining(Subject s) {
        LocalDate day = today();
        if (s.userId() != null) return Math.max(0, props.userDailyLimit() - repo.currentCount(SubjectType.USER, s.userId().toString(), day));
        int byId = props.guestDailyLimit() - repo.currentCount(SubjectType.GUEST, s.anonId(), day);
        int byIp = props.ipDailyLimit() - repo.currentCount(SubjectType.IP, s.ipHash(), day);
        return Math.max(0, Math.min(byId, byIp));
    }

    public int limit(Subject s) {
        return s.userId() != null ? props.userDailyLimit() : props.guestDailyLimit();
    }

    private void consume(Subject s) {
        LocalDate day = today();
        long wait = Math.max(1, Duration.between(OffsetDateTime.now(clock), day.plusDays(1).atStartOfDay(ZONE)).toSeconds());
        tx.executeWithoutResult(st -> {
            boolean ok;
            if (s.userId() != null) {
                ok = repo.tryIncrement(SubjectType.USER, s.userId().toString(), day, props.userDailyLimit()).isPresent();
            } else {
                ok = repo.tryIncrement(SubjectType.GUEST, s.anonId(), day, props.guestDailyLimit()).isPresent()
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
        long started = System.nanoTime();
        boolean more = "more".equals(mode);
        if (!more && !"new".equals(mode == null ? "new" : mode)) throw new FieldValidationException("mode", "mode ต้องเป็น new หรือ more");
        String msg = message == null ? "" : message.strip();
        if (!more && msg.isEmpty()) throw new FieldValidationException("message", "กรุณาพิมพ์ความต้องการ");
        if (msg.length() > props.messageMaxLength()) {
            throw new FieldValidationException("message", "พิมพ์ได้ไม่เกิน " + props.messageMaxLength() + " ตัวอักษร");
        }
        List<ChatTurn> history = trimHistory(rawHistory);

        Conditions c = more ? tokens.verify(token)
                : parser().parse(msg, history.stream().filter(t -> !"assistant".equals(t.role())).map(ChatTurn::text).toList());
        if (!more) consume(s);

        ReentrantLock lock = locks[Math.floorMod(s.lockKey().hashCode(), LOCK_STRIPES)];
        lock.lock();
        try {
            Collection<Menu> menus = index.menus().values();
            List<String> allergies = allergies(s);
            Map<String, Double> profile = s.userId() != null ? profiles.profileFor(s.userId()) : Map.of();
            PoolBuilder.Pool pool = poolBuilder.build(menus, c, allergies,
                    m -> m.tags().stream().mapToDouble(t -> profile.getOrDefault(t, 0d)).sum());
            List<String> notices = new ArrayList<>(c.notices());
            notices.addAll(pool.notices());

            if (pool.ids().isEmpty()) {
                Answer a = new Answer(List.of(), writer.withUnsupported(NO_MATCH_REPLY, c), false, "fallback", List.of("pool-empty"));
                return finish(s, c, a, notices, List.of(), pool.ids().size(), more, false, started);
            }
            List<RotationPicker.Shown> shown = repo.history(s.userId(), s.anonKey());
            // เมนูต่างสูตรแต่ชื่อเดียวกัน (เช่น "ซุปฟักทอง" 2 สูตร) นับเป็นจานเดียว — ผู้ใช้จะไม่เห็นชื่อซ้ำก่อนครบรอบ
            Dedup d = dedupeByName(pool.ids(), shown);
            RotationPicker.Selection sel = picker.pick(d.pool(), d.history(), c.count(), props.extraCandidates(), random);
            Map<UUID, Menu> byId = index.menus();
            List<Menu> candidates = sel.candidates().stream().map(byId::get).filter(Objects::nonNull).toList();
            Answer a = writer.write(more ? "ขอเมนูอื่น" : msg, history, pool.effective(), candidates, sel.mandatory(), sel.count());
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
        Map<UUID, Menu> byId = index.menus();
        Set<UUID> liked = new HashSet<>();
        if (s.userId() != null) {
            for (UUID id : picks) if (likes.existsLike(s.userId(), id)) liked.add(id);
        }
        List<RecipeOut> recipes = picks.stream().map(byId::get).filter(Objects::nonNull)
                .map(m -> new RecipeOut(m.id(), m.shortName(), m.menuName(), m.imageUrl(), null,
                        presentation.highlights(json(m.tags()), 3).stream().map(ch -> ch.label()).toList(), liked.contains(m.id())))
                .toList();
        // log ไม่มีข้อความผู้ใช้: แค่ขนาด pool / จำนวน / key ของเงื่อนไข / เวลา / source
        log.info("ai-chat mode={} source={} pool={} requested={} shown={} prefs={} cats={} meal={} include={} exclude={} unsupported={} rotated={} rejected={} ms={}",
                more ? "more" : "new", a.source(), poolSize, c.count(), recipes.size(), new TreeSet<>(c.preferenceKeys()),
                new TreeSet<>(c.categories()),
                c.mealTime(), c.includeKeywords().size(), c.excludeKeywords().size() + c.excludePreferenceKeys().size(),
                c.unsupported(), rotated, a.rejected(), (System.nanoTime() - started) / 1_000_000);
        List<String> unsupportedLabels = c.unsupported().stream()
                .map(k -> props.unsupported().containsKey(k) ? props.unsupported().get(k).label() : k).toList();
        return new Reply(a.reply(), List.copyOf(new LinkedHashSet<>(notices)), recipes, c.count(), unsupportedLabels,
                tokens.sign(c), a.source(), a.offTopic());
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

    private List<String> allergies(Subject s) {
        if (s.userId() == null) return List.of();
        List<String> out = new ArrayList<>();
        users.findById(s.userId()).ifPresent(u -> {
            JsonNode a = u.getAllergies();
            if (a != null && a.isArray()) a.forEach(x -> { if (x.isTextual() && !x.asText().isBlank()) out.add(x.asText()); });
        });
        return out;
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
