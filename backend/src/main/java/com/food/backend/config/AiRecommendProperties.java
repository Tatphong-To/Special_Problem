package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/** `app.ai-recommend.*` จาก ai-recommend-rules.yml — กฎทั้งหมดของหน้าแนะนำเมนูด้วย AI (ดูคำอธิบายในไฟล์ yml) */
@ConfigurationProperties(prefix = "app.ai-recommend")
public record AiRecommendProperties(
        int userDailyLimit,
        int guestDailyLimit,
        int ipDailyLimit,
        int usageRetentionDays,
        int guestHistoryRetentionDays,
        int messageMaxLength,
        int historyMax,
        int defaultCount,
        int broadCount,
        int maxCount,
        int extraCandidates,
        List<String> chips,
        double poolMinScoreRatio,
        double weightPreference,
        double weightInclude,
        double weightMealTime,
        double weightProfile,
        int cooldownMax,
        int conditionsTokenHours,
        List<String> countUnits,
        List<NumberWord> numberWords,
        List<String> broadCountPhrases,
        List<String> continuePhrases,
        List<String> negationPrefixes,
        Map<String, MealTime> mealTimes,
        Map<String, List<String>> preferenceWords,
        List<String> includeWords,
        Map<String, Unsupported> unsupported,
        List<String> foodWords,
        int mainIngredientPositions,
        int strongMatchMin,
        double weightIncludeMinor,
        List<IncludeException> includeExceptions,
        List<MenuCategory> menuCategories,
        int maxCountPerMeal,
        List<StandaloneMealWord> mealStandaloneWords,
        List<String> mealAllDayWords,
        List<String> mealAllDay,
        List<TypoFix> typoFixes,
        Map<String, List<String>> preferenceNameWords,
        List<PreferenceNameException> preferenceNameExceptions,
        List<String> mealRepeatIgnoreWords
) {
    public AiRecommendProperties {
        includeExceptions = includeExceptions == null ? List.of() : includeExceptions;
        menuCategories = menuCategories == null ? List.of() : menuCategories;
        maxCountPerMeal = maxCountPerMeal <= 0 ? 3 : maxCountPerMeal;
        mealStandaloneWords = mealStandaloneWords == null ? List.of() : mealStandaloneWords;
        mealAllDayWords = mealAllDayWords == null ? List.of() : mealAllDayWords;
        mealAllDay = mealAllDay == null ? List.of() : mealAllDay;
        typoFixes = typoFixes == null ? List.of() : typoFixes;
        preferenceNameWords = preferenceNameWords == null ? Map.of() : preferenceNameWords;
        preferenceNameExceptions = preferenceNameExceptions == null ? List.of() : preferenceNameExceptions;
        mealRepeatIgnoreWords = mealRepeatIgnoreWords == null ? List.of() : mealRepeatIgnoreWords;
    }

    /** ชื่อเมนูที่มีคำของความชอบ key แต่ไม่ใช่ความชอบนั้น (เช่น sweet ← ขนมจีน) */
    public record PreferenceNameException(String key, List<String> except) {
        public PreferenceNameException {
            except = except == null ? List.of() : except;
        }
    }

    /** คำที่นับเป็นมื้อเฉพาะเมื่อยืนเดี่ยว (เช่น "กลาง" → lunch) */
    public record StandaloneMealWord(String word, String meal) {
    }

    /** คำสะกดผิด → คำที่ถูก (แก้ก่อนแปลงข้อความ) */
    public record TypoFix(String from, String to) {
    }

    /** คำที่มี word อยู่ข้างในแต่ไม่นับเป็น word (เช่น ฟักทอง ← เมล็ดฟักทอง) */
    public record IncludeException(String word, List<String> except) {
        public IncludeException {
            except = except == null ? List.of() : except;
        }
    }

    /**
     * ประเภทเมนูที่ไม่แนะนำ ยกเว้นผู้ใช้พูดถึงเอง (ดู menu-categories ใน yml).
     * releases ไม่ว่าง = ประเภท "ปลดล็อกเพิ่ม" (ไม่ล็อกเอง): ถูกปลดล็อกแล้ว เมนูในประเภทนี้พ้นจากประเภทใน releases ด้วย
     */
    public record MenuCategory(String key, String label, List<String> tags, List<String> namePatterns,
                               List<String> titlePatterns, List<String> words, List<String> allowWords,
                               List<String> releases) {
        public MenuCategory {
            releases = releases == null ? List.of() : releases;
            tags = tags == null ? List.of() : tags;
            namePatterns = namePatterns == null ? List.of() : namePatterns;
            titlePatterns = titlePatterns == null ? List.of() : titlePatterns;
            words = words == null ? List.of() : words;
            allowWords = allowWords == null ? List.of() : allowWords;
        }
    }

    public record NumberWord(String word, int value) {
    }

    /**
     * มื้อ: เมนูอยู่ในมื้อนี้ถ้ามี tag ใน tags และ (มี tag ใน keep-tags หรือชื่อสั้นตรง keep-name-patterns
     * หรือไม่มี tag ใน exclude-tags) — keep ชนะ exclude-tags แต่ไม่ชนะข้อห้ามของผู้ใช้ (ตรวจแยกใน PoolBuilder.forbidden)
     */
    public record MealTime(String label, List<String> words, List<String> tags, List<String> excludeTags,
                           List<String> keepTags, List<String> keepNamePatterns) {
        public MealTime {
            excludeTags = excludeTags == null ? List.of() : excludeTags;
            keepTags = keepTags == null ? List.of() : keepTags;
            keepNamePatterns = keepNamePatterns == null ? List.of() : keepNamePatterns;
        }
    }

    public record Unsupported(String label, List<String> words, String reply) {
    }
}
