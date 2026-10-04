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
        List<MenuCategory> menuCategories
) {
    public AiRecommendProperties {
        includeExceptions = includeExceptions == null ? List.of() : includeExceptions;
        menuCategories = menuCategories == null ? List.of() : menuCategories;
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

    public record MealTime(String label, List<String> words, List<String> tags) {
    }

    public record Unsupported(String label, List<String> words, String reply) {
    }
}
