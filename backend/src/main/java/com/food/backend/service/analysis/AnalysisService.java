package com.food.backend.service.analysis;

import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.api.analysis.dto.AnalysisDtos.*;
import com.food.backend.config.AnalysisProperties;
import com.food.backend.config.AnalysisProperties.FoodGroup;
import com.food.backend.config.AnalysisProperties.Level;
import com.food.backend.domain.analysis.AnalysisStatus;
import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.domain.analysis.EatingAnalysisRecommendation;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.EatingAnalysisMealRepository;
import com.food.backend.repository.EatingAnalysisRecommendationRepository;
import com.food.backend.repository.EatingAnalysisRepository;
import com.food.backend.service.analysis.MenuFacts.Facts;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * วิเคราะห์พฤติกรรมการกิน — ทุกเมธอดรับ userId จาก token และคืนเฉพาะข้อมูลของผู้ใช้คนนั้น (ของคนอื่น = 404).
 * วันที่ = วันตามเวลาไทย; เลือกได้ย้อนหลังไม่เกิน review-days วัน (รวมวันนี้)
 */
@Service
public class AnalysisService {

    public static final String LIMIT_CODE = "ANALYSIS_DAILY_LIMIT";
    private static final DateTimeFormatter TH_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final List<AnalysisStatus> RUNNING =
            List.of(AnalysisStatus.PENDING, AnalysisStatus.FOOD_GROUPS, AnalysisStatus.RISK, AnalysisStatus.SUMMARY);
    private static final Map<String, String> CATEGORY_ICONS = Map.of(
            AnalysisProperties.BENEFICIAL, "🥗", AnalysisProperties.LIMIT, "🍟",
            AnalysisProperties.SWEET_FAT_SALT, "🧂", AnalysisProperties.PATTERN, "🍽️");
    /** ชื่อด้านคะแนน (หน้าผลวิเคราะห์ + ภาพรวมการวิเคราะห์ของแอดมิน) */
    public static final Map<String, String> CATEGORY_LABELS = Map.of(
            AnalysisProperties.BENEFICIAL, "การกินอาหารที่มีประโยชน์", AnalysisProperties.LIMIT, "การกินอาหารที่ควรจำกัด",
            AnalysisProperties.SWEET_FAT_SALT, "หวาน มัน เค็ม", AnalysisProperties.PATTERN, "รูปแบบการกิน");

    private final EatingAnalysisRepository analyses;
    private final EatingAnalysisMealRepository meals;
    private final EatingAnalysisRecommendationRepository recommendations;
    private final DayMeals dayMeals;
    private final MenuFacts menus;
    private final AnalysisRules rules;
    private final AnalysisRunner runner;
    private final RecipePresentation presentation;
    private final TaskExecutor executor;
    private final Clock clock;

    public AnalysisService(EatingAnalysisRepository analyses, EatingAnalysisMealRepository meals,
                           EatingAnalysisRecommendationRepository recommendations, DayMeals dayMeals,
                           MenuFacts menus, AnalysisRules rules, AnalysisRunner runner, RecipePresentation presentation,
                           @Qualifier("analysisExecutor") TaskExecutor executor, Clock clock) {
        this.analyses = analyses;
        this.meals = meals;
        this.recommendations = recommendations;
        this.dayMeals = dayMeals;
        this.menus = menus;
        this.rules = rules;
        this.runner = runner;
        this.presentation = presentation;
        this.executor = executor;
        this.clock = clock;
    }

    // ---------------- config / review ----------------

    public AnalysisConfig config() {
        AnalysisProperties p = rules.props();
        return new AnalysisConfig(
                p.foodGroups().stream().map(g -> new GroupInfo(g.key(), g.label(), g.example())).toList(),
                p.questions().stream().map(q -> new QuestionInfo(q.key(), q.text(),
                        q.options().stream().map(o -> new OptionInfo(o.value(), o.label())).toList())).toList(),
                today(), p.reviewDays(), p.dailyLimit(),
                rules.slots().stream().map(s -> new SlotInfo(s.key(), s.label())).toList(), dayMeals.manualLimit());
    }

    /** รายการมื้อของวันนั้น (เวลาไทย) หลังแก้: ถูกใจ + เพิ่มเอง − ที่ลบ, มื้อ + หมู่อาหาร + ภาพรวม 5 หมู่ */
    @Transactional(readOnly = true)
    public Review review(UUID userId, LocalDate date) {
        LocalDate d = date == null ? today() : checkDate(date);
        List<DayMeals.Entry> entries = dayMeals.of(userId, d);
        Map<UUID, Facts> facts = menus.of(entries.stream().map(DayMeals.Entry::recipeId).distinct().toList());
        Set<String> present = new HashSet<>();
        List<ReviewItem> items = new ArrayList<>();
        for (DayMeals.Entry e : entries) {
            Facts f = facts.get(e.recipeId());
            List<String> groups = f == null ? List.of() : f.groups();
            present.addAll(groups);
            items.add(new ReviewItem(e.id(), e.source(), e.recipeId(), presentation.shortName(e.recipeId(), e.menuName()), e.menuName(),
                    RecipePresentation.safeHttpUrl(e.imageUrl()), e.at(), e.slot(), rules.mealSlotLabel(e.slot()), groups));
        }
        boolean isToday = d.equals(today());
        return new Review(d, isToday, items.size(), items, overview(present, !items.isEmpty(), isToday, d),
                rules.mealSlot(OffsetDateTime.now(clock)).key(), dayMeals.manualCount(userId, d), dayMeals.manualLimit());
    }

    // ---------------- แก้รายการมื้อ (หน้าตรวจสอบเมนู) — คืนรายการของวันนั้นหลังแก้ ----------------

    @Transactional
    public Review addMeal(UUID userId, AddMealRequest req) {
        return review(userId, dayMeals.add(userId, req.date(), req.recipeId(), req.mealSlot()));
    }

    @Transactional
    public Review updateMeal(UUID userId, UUID itemId, UpdateMealRequest req) {
        return review(userId, dayMeals.update(userId, itemId, req.mealSlot(), req.excluded()));
    }

    /** ลบออกจากรายการ (ไม่ยกเลิกการถูกใจ) — เลิกทำด้วย PATCH excluded=false */
    @Transactional
    public Review removeMeal(UUID userId, UUID itemId) {
        return review(userId, dayMeals.update(userId, itemId, null, true));
    }

    private Overview overview(Set<String> present, boolean hasItems, boolean isToday, LocalDate d) {
        List<String> missing = rules.missing(present);
        String when = isToday ? "วันนี้" : "วันที่ " + d.format(TH_DATE);
        String message = null;
        if (hasItems) {
            message = missing.isEmpty()
                    ? when + "คุณกินครบ 5 หมู่แล้ว"
                    : "ระบบตรวจพบว่าคุณยังขาดสารอาหารในหมวด" + String.join(", ", rules.foodGroups().stream()
                    .filter(g -> missing.contains(g.key())).map(AdviceService::groupWithExample).toList())
                    + " สำหรับ" + when;
        }
        return new Overview(marks(present), missing, missing.isEmpty() && hasItems, message);
    }

    @Transactional(readOnly = true)
    public LatestSummary latestSummary(UUID userId) {
        List<EatingAnalysis> top = analyses.findTop2ByUserIdAndStatusOrderByCreatedAtDesc(userId, AnalysisStatus.DONE);
        int todayCount = dayMeals.of(userId, today()).size();
        if (top.isEmpty()) return new LatestSummary(null, null, todayCount);
        EatingAnalysis last = top.get(0);
        Integer delta = top.size() > 1 ? last.getTotalScore() - top.get(1).getTotalScore() : null;
        return new LatestSummary(new LatestResult(last.getId(), last.getAnalysisDate(), last.getTotalScore(), 100,
                levelInfo(last.getLevel())), delta, todayCount);
    }

    // ---------------- create / status / result / retry ----------------

    @Transactional
    public Created create(UUID userId, CreateAnalysisRequest req) {
        LocalDate d = checkDate(req.date());
        Map<String, String> answers = rules.validateAnswers(req.answers());
        OffsetDateTime dayStart = today().atStartOfDay(AnalysisRules.ZONE).toOffsetDateTime();
        if (analyses.countByUserIdAndCreatedAtGreaterThanEqual(userId, dayStart) >= rules.props().dailyLimit()) {
            long wait = Math.max(1, Duration.between(OffsetDateTime.now(clock), dayStart.plusDays(1)).toSeconds());
            throw new TooManyRequestsException(LIMIT_CODE,
                    "วันนี้วิเคราะห์ครบ " + rules.props().dailyLimit() + " ครั้งแล้ว ลองใหม่พรุ่งนี้", wait);
        }
        if (dayMeals.of(userId, d).isEmpty()) {
            throw new FieldValidationException("date", AnalysisRunner.NoMealsException.MESSAGE);
        }
        EatingAnalysis a = new EatingAnalysis();
        a.setUserId(userId);
        a.setAnalysisDate(d);
        a.setWeightKg(req.weightKg().setScale(1, RoundingMode.HALF_UP));
        a.setHeightCm(req.heightCm().setScale(1, RoundingMode.HALF_UP));
        a.setAge(req.age());
        a.setGender(req.gender());
        a.setAnswers(answers);
        a.moveTo(AnalysisStatus.PENDING);
        a.setCreatedAt(OffsetDateTime.now(clock));
        UUID id = analyses.save(a).getId();
        startAfterCommit(id);
        return new Created(id);
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId, UUID id) {
        EatingAnalysis a = own(userId, id);
        return new Status(a.getId(), a.getStatus().name(), a.getStep(), a.getFailureReason());
    }

    /** ลองใหม่ได้เมื่อ FAILED หรือค้างนานเกิน stale-after-seconds; กำลังทำ/เสร็จแล้ว → คืนสถานะเดิม */
    @Transactional
    public Status retry(UUID userId, UUID id) {
        EatingAnalysis a = own(userId, id);
        boolean stale = RUNNING.contains(a.getStatus()) && a.getCreatedAt()
                .isBefore(OffsetDateTime.now(clock).minusSeconds(rules.props().staleAfterSeconds()));
        if (a.getStatus() == AnalysisStatus.FAILED || stale) {
            a.moveTo(AnalysisStatus.PENDING);
            a.setFailureReason(null);
            a.setFinishedAt(null);
            a.setCreatedAt(OffsetDateTime.now(clock));
            analyses.save(a);
            startAfterCommit(id);
        }
        return new Status(a.getId(), a.getStatus().name(), a.getStep(), a.getFailureReason());
    }

    @Transactional(readOnly = true)
    public Result result(UUID userId, UUID id) {
        EatingAnalysis a = own(userId, id);
        Map<String, List<String>> fg = a.getFoodGroups() == null ? Map.of() : a.getFoodGroups();
        List<String> present = fg.getOrDefault("present", List.of());
        List<String> missing = fg.getOrDefault("missing", List.of());
        boolean done = a.getStatus() == AnalysisStatus.DONE;

        PersonInfo person = new PersonInfo(a.getWeightKg(), a.getHeightCm(), a.getAge(), a.getGender(),
                AnalysisRunner.GENDER_LABELS.getOrDefault(a.getGender(), a.getGender()), a.getBmi(), a.getBmiCategory());
        Scores scores = a.getTotalScore() == null ? null : new Scores(List.of(
                score(AnalysisProperties.BENEFICIAL, a.getScoreBeneficial()),
                score(AnalysisProperties.LIMIT, a.getScoreLimit()),
                score(AnalysisProperties.SWEET_FAT_SALT, a.getScoreSweetFatSalt()),
                score(AnalysisProperties.PATTERN, a.getScorePattern())), a.getTotalScore(), 100, levelInfo(a.getLevel()));

        List<Meal> eaten = meals.findByAnalysisIdOrderByPosition(id).stream()
                .map(m -> new Meal(m.getRecipeId(), presentation.shortName(m.getRecipeId(), m.getMenuName()),
                        rules.mealSlotLabel(m.getMealSlot()), m.getFoodGroups())).toList();

        List<UUID> recIds = recommendations.findByAnalysisIdOrderByRank(id).stream()
                .map(EatingAnalysisRecommendation::getRecipeId).toList();
        Map<UUID, Facts> facts = menus.of(recIds);
        List<RecommendedMenu> recs = recIds.stream().map(facts::get).filter(Objects::nonNull)
                .map(f -> new RecommendedMenu(f.id(), presentation.shortName(f.id(), f.menuName()), f.menuName(),
                        RecipeImage.card(f.cdnImageUrl()), null)).toList();

        return new Result(a.getId(), a.getAnalysisDate(), a.getStatus().name(), person,
                done ? marks(new HashSet<>(present)) : List.of(), missing, done && missing.isEmpty(), scores,
                a.getAdvice(), a.getAdviceSource(), eaten, recs, a.getCreatedAt());
    }

    /** server restart ระหว่างทำงาน → งานค้าง (thread หายไปแล้ว) เป็น FAILED ให้ผู้ใช้กดลองใหม่ */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void failInterruptedOnStartup() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        analyses.failStale(RUNNING, now, now, "ระบบเริ่มใหม่ระหว่างประมวลผล");
    }

    // ---------------- helpers ----------------

    private void startAfterCommit(UUID id) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    executor.execute(() -> runner.run(id));
                }
            });
        } else {
            executor.execute(() -> runner.run(id));
        }
    }

    private EatingAnalysis own(UUID userId, UUID id) {
        return analyses.findByIdAndUserId(id, userId).orElseThrow(() -> new NotFoundException("analysis"));
    }

    private LocalDate today() {
        return dayMeals.today();
    }

    private LocalDate checkDate(LocalDate d) {
        return dayMeals.checkDate(d);
    }

    private List<GroupMark> marks(Set<String> present) {
        return rules.foodGroups().stream().map(g -> new GroupMark(g.key(), g.label(), present.contains(g.key()))).toList();
    }

    private ScoreInfo score(String key, Integer value) {
        return new ScoreInfo(key, CATEGORY_LABELS.get(key), CATEGORY_ICONS.get(key), value == null ? 0 : value,
                rules.props().scoring().maxPerCategory());
    }

    LevelInfo levelInfo(String code) {
        Level l = code == null ? null : rules.levelByCode(code);
        return l == null ? null : new LevelInfo(l.code(), l.label(), l.tone());
    }

    /** ใช้ในหน้าประวัติ */
    public List<FoodGroup> foodGroups() {
        return rules.foodGroups();
    }
}
