package com.food.backend.service.analysis;

import com.food.backend.config.AnalysisProperties.Level;
import com.food.backend.domain.analysis.AnalysisStatus;
import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.domain.analysis.EatingAnalysisMeal;
import com.food.backend.domain.analysis.EatingAnalysisRecommendation;
import com.food.backend.domain.recipe.UserRecipeLike;
import com.food.backend.domain.user.User;
import com.food.backend.repository.EatingAnalysisMealRepository;
import com.food.backend.repository.EatingAnalysisRecommendationRepository;
import com.food.backend.repository.EatingAnalysisRepository;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.analysis.AnalysisRules.Bmi;
import com.food.backend.service.analysis.AnalysisRules.ScoreInput;
import com.food.backend.service.analysis.AnalysisRules.Scores;
import com.food.backend.service.analysis.MenuFacts.Facts;
import com.food.backend.service.recipe.RecipePresentation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * ทำงานวิเคราะห์ทีละขั้น (เรียกจาก thread pool `analysisExecutor`). แต่ละขั้น commit แยกกัน → GET status เห็นสถานะจริง:
 * 1 FOOD_GROUPS: เก็บ snapshot เมนูที่ถูกใจของวันนั้น + หมู่อาหาร
 * 2 RISK: BMI + คะแนน 4 ด้าน + ระดับ (โค้ดล้วน)
 * 3 SUMMARY: เมนูแนะนำ (โค้ด) + คำแนะนำ (LLM / template) → DONE และบันทึกข้อมูลพื้นฐานกลับโปรไฟล์ถ้าต่างจากเดิม
 * error ใด ๆ → FAILED (ลองใหม่ได้)
 */
@Component
public class AnalysisRunner {

    private static final Logger log = LoggerFactory.getLogger(AnalysisRunner.class);
    static final Map<String, String> GENDER_LABELS = Map.of("male", "ชาย", "female", "หญิง", "other", "อื่นๆ");

    private final EatingAnalysisRepository analyses;
    private final EatingAnalysisMealRepository meals;
    private final EatingAnalysisRecommendationRepository recommendations;
    private final UserRecipeLikeRepository likes;
    private final UserRepository users;
    private final MenuFacts menus;
    private final AnalysisRules rules;
    private final RecommendationService recommender;
    private final AdviceService advisor;
    private final RecipePresentation presentation;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AnalysisRunner(EatingAnalysisRepository analyses, EatingAnalysisMealRepository meals,
                          EatingAnalysisRecommendationRepository recommendations, UserRecipeLikeRepository likes,
                          UserRepository users, MenuFacts menus, AnalysisRules rules, RecommendationService recommender,
                          AdviceService advisor, RecipePresentation presentation, TransactionTemplate tx, Clock clock) {
        this.analyses = analyses;
        this.meals = meals;
        this.recommendations = recommendations;
        this.likes = likes;
        this.users = users;
        this.menus = menus;
        this.rules = rules;
        this.recommender = recommender;
        this.advisor = advisor;
        this.presentation = presentation;
        this.tx = tx;
        this.clock = clock;
    }

    public void run(UUID id) {
        long started = System.nanoTime();
        try {
            List<String> present = tx.execute(s -> foodGroups(id));
            tx.executeWithoutResult(s -> risk(id, present));
            summary(id);
            log.info("analysis {} done in {} ms", id, (System.nanoTime() - started) / 1_000_000);
        } catch (Exception e) {
            log.warn("analysis {} failed: {}", id, e.toString());
            tx.executeWithoutResult(s -> analyses.findById(id).ifPresent(a -> {
                a.moveTo(AnalysisStatus.FAILED);
                a.setFailureReason(e instanceof NoMealsException ? NoMealsException.MESSAGE : "ประมวลผลไม่สำเร็จ");
                a.setFinishedAt(OffsetDateTime.now(clock));
                analyses.save(a);
            }));
        }
    }

    // ---------------- ขั้นที่ 1 ----------------

    private List<String> foodGroups(UUID id) {
        EatingAnalysis a = analyses.findById(id).orElseThrow();
        a.moveTo(AnalysisStatus.FOOD_GROUPS);
        analyses.saveAndFlush(a);

        List<UserRecipeLike> liked = likedOn(a.getUserId(), a.getAnalysisDate());
        if (liked.isEmpty()) throw new NoMealsException();
        Map<UUID, Facts> facts = menus.of(liked.stream().map(l -> l.getRecipe().getMenuId()).toList());

        meals.deleteByAnalysis(id);
        Set<String> present = new HashSet<>();
        int pos = 1;
        for (UserRecipeLike l : liked) {
            Facts f = facts.get(l.getRecipe().getMenuId());
            List<String> groups = f == null ? List.of() : f.groups();
            present.addAll(groups);
            EatingAnalysisMeal m = new EatingAnalysisMeal();
            m.setAnalysisId(id);
            m.setRecipeId(l.getRecipe().getMenuId());
            m.setMenuName(l.getRecipe().getMenuName());
            m.setMealSlot(rules.mealSlot(l.getCreatedAt()).key());
            m.setLikedAt(l.getCreatedAt());
            m.setFoodGroups(groups);
            m.setPosition(pos++);
            meals.save(m);
        }
        List<String> ordered = rules.ordered(present);
        a.setFoodGroups(Map.of("present", ordered, "missing", rules.missing(present)));
        analyses.save(a);
        return ordered;
    }

    // ---------------- ขั้นที่ 2 ----------------

    private void risk(UUID id, List<String> present) {
        EatingAnalysis a = analyses.findById(id).orElseThrow();
        a.moveTo(AnalysisStatus.RISK);
        analyses.saveAndFlush(a);

        List<EatingAnalysisMeal> eaten = meals.findByAnalysisIdOrderByPosition(id);
        Map<UUID, Facts> facts = menus.of(eaten.stream().map(EatingAnalysisMeal::getRecipeId).filter(Objects::nonNull).toList());
        int fried = 0, processed = 0, dessert = 0;
        for (EatingAnalysisMeal m : eaten) {
            Facts f = m.getRecipeId() == null ? null : facts.get(m.getRecipeId());
            if (f == null) continue;
            if (f.fried()) fried++;
            if (f.processed()) processed++;
            if (f.dessert()) dessert++;
        }
        Scores s = rules.score(new ScoreInput(Set.copyOf(present), eaten.size(), fried, processed, dessert, a.getAnswers()));
        Bmi bmi = rules.bmi(a.getWeightKg(), a.getHeightCm());
        a.setBmi(bmi.value());
        a.setBmiCategory(bmi.category());
        a.setScoreBeneficial(s.beneficial());
        a.setScoreLimit(s.limit());
        a.setScoreSweetFatSalt(s.sweetFatSalt());
        a.setScorePattern(s.pattern());
        a.setTotalScore(s.total());
        a.setLevel(rules.level(s.total()).code());
        analyses.save(a);
    }

    // ---------------- ขั้นที่ 3 (LLM อยู่นอกทรานแซกชัน) ----------------

    private void summary(UUID id) {
        EatingAnalysis a = tx.execute(s -> {
            EatingAnalysis x = analyses.findById(id).orElseThrow();
            x.moveTo(AnalysisStatus.SUMMARY);
            return analyses.saveAndFlush(x);
        });
        List<EatingAnalysisMeal> eaten = meals.findByAnalysisIdOrderByPosition(id);
        List<String> missing = a.getFoodGroups().getOrDefault("missing", List.of());
        Scores scores = new Scores(a.getScoreBeneficial(), a.getScoreLimit(), a.getScoreSweetFatSalt(), a.getScorePattern());

        List<UUID> picked = recommender.pick(a.getUserId(), missing, a.getScoreLimit(),
                eaten.stream().map(EatingAnalysisMeal::getRecipeId).filter(Objects::nonNull).toList());

        Level level = rules.levelByCode(a.getLevel());
        AdviceService.Advice advice = advisor.write(new AdviceService.Context(
                a.getAge(), GENDER_LABELS.getOrDefault(a.getGender(), a.getGender()), a.getBmi().toPlainString(),
                a.getBmiCategory(), labels(a.getFoodGroups().getOrDefault("present", List.of())), labelsWithExample(missing),
                scores, a.getTotalScore(), level == null ? "" : level.label(),
                eaten.stream().map(m -> presentation.shortName(m.getMenuName())).toList(),
                rules.answerLabels(a.getAnswers()), a.getFoodGroups().getOrDefault("present", List.of()), missing));

        tx.executeWithoutResult(s -> {
            EatingAnalysis x = analyses.findById(id).orElseThrow();
            recommendations.deleteByAnalysis(id);
            int rank = 1;
            for (UUID r : picked) recommendations.save(new EatingAnalysisRecommendation(id, rank++, r));
            x.setAdvice(advice.text());
            x.setAdviceSource(advice.source());
            x.setLlmModel(advice.model());
            x.moveTo(AnalysisStatus.DONE);
            x.setFailureReason(null);
            x.setFinishedAt(OffsetDateTime.now(clock));
            analyses.save(x);
            saveProfile(x);
        });
    }

    /** ข้อมูลพื้นฐานที่กรอกใน pop-up ต่างจากโปรไฟล์ → บันทึกกลับ (หลังวิเคราะห์สำเร็จเท่านั้น) */
    private void saveProfile(EatingAnalysis a) {
        User u = users.findById(a.getUserId()).orElse(null);
        if (u == null) return;
        boolean changed = !Objects.equals(u.getAge(), a.getAge())
                || !Objects.equals(u.getGender(), a.getGender())
                || u.getWeightKg() == null || u.getWeightKg().compareTo(a.getWeightKg()) != 0
                || u.getHeightCm() == null || u.getHeightCm().compareTo(a.getHeightCm()) != 0;
        if (!changed) return;
        u.setAge(a.getAge());
        u.setGender(a.getGender());
        u.setWeightKg(a.getWeightKg());
        u.setHeightCm(a.getHeightCm());
        users.save(u);
    }

    List<UserRecipeLike> likedOn(UUID userId, LocalDate date) {
        OffsetDateTime from = date.atStartOfDay(AnalysisRules.ZONE).toOffsetDateTime();
        return likes.findByUserBetween(userId, from, from.plusDays(1));
    }

    private List<String> labels(List<String> keys) {
        return rules.foodGroups().stream().filter(g -> keys.contains(g.key())).map(g -> g.label()).toList();
    }

    private List<String> labelsWithExample(List<String> keys) {
        return rules.foodGroups().stream().filter(g -> keys.contains(g.key())).map(AdviceService::groupWithExample).toList();
    }

    static class NoMealsException extends RuntimeException {
        static final String MESSAGE = "ไม่มีเมนูที่บันทึกในวันที่เลือก";

        NoMealsException() {
            super(MESSAGE);
        }
    }
}
