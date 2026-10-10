package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/**
 * `app.analysis.*` จาก analysis-rules.yml — กฎทั้งหมดของการวิเคราะห์พฤติกรรมการกิน (ดูคำอธิบายในไฟล์ yml).
 * ด้านคะแนน (category) ใช้ id: beneficial, limit, sweet-fat-salt, pattern
 */
@ConfigurationProperties(prefix = "app.analysis")
public record AnalysisProperties(
        int dailyLimit,
        int reviewDays,
        int manualMealsPerDay,
        int recommendationCount,
        long staleAfterSeconds,
        List<FoodGroup> foodGroups,
        List<MealSlot> mealSlots,
        Slot defaultMealSlot,
        List<BmiCategory> bmiCategories,
        Scoring scoring,
        List<Level> levels,
        List<Question> questions,
        AdviceTemplates adviceTemplates,
        AdviceCheck adviceCheck,
        Dashboard dashboard
) {
    public static final String BENEFICIAL = "beneficial";
    public static final String LIMIT = "limit";
    public static final String SWEET_FAT_SALT = "sweet-fat-salt";
    public static final String PATTERN = "pattern";

    public record FoodGroup(String key, String label, String example) {
    }

    /** from/to = "HH:mm" เวลาไทย รวมปลายทั้งสองข้าง */
    public record MealSlot(String key, String label, String from, String to) {
    }

    public record Slot(String key, String label) {
    }

    /** below = null → ระดับสุดท้าย */
    public record BmiCategory(Double below, String label, String tone) {
    }

    public record Scoring(int maxPerCategory, Beneficial beneficial, Limit limit, SweetFatSalt sweetFatSalt,
                          Pattern pattern, int avoidFriedBelow) {
    }

    public record Beneficial(int perGroup, int vegAndFruitBonus) {
    }

    public record Limit(int perFriedMenu, int perProcessedMenu, List<String> friedTags, List<String> processedKeywords) {
    }

    public record SweetFatSalt(int perDessertMenu) {
    }

    public record Pattern(int minMeals, int minMealsPoints) {
    }

    public record Level(String code, int min, String label, String tone) {
    }

    public record Question(String key, String text, String category, List<Option> options) {
    }

    public record Option(String value, String label, int points) {
    }

    public record AdviceTemplates(int lowScore, Map<String, String> missingGroup, Map<String, String> lowCategory,
                                  String allGood) {
    }

    /** หน้า Dashboard: ป้ายจำนวนหมู่ + การ์ด "ปริมาณสารอาหาร" (ตอนนี้ = สัดส่วนหมู่อาหาร) */
    public record Dashboard(List<Level> groupStatus, Nutrients nutrients) {
    }

    public record Nutrients(List<String> order, Map<String, String> labels, int enoughPercent, Tone enough, Tone low,
                            String note) {
    }

    public record Tone(String label, String tone) {
    }

    /** คำที่ใช้ตรวจคำแนะนำจาก LLM ว่าสรุปเรื่องหมู่อาหารตรงกับผลจากโค้ด (ดู analysis-rules.yml) */
    public record AdviceCheck(List<String> completePhrases, List<String> incompletePhrases, List<String> lackWords,
                              int lackWindow, List<String> ignoreWords, Map<String, List<String>> groupWords) {
    }
}
