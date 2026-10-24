package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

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
        List<String> mealRepeatIgnoreWords,
        List<String> nutritionClaimWords,
        List<String> nutritionClaimDisclaimers,
        List<String> timingPhrasePatterns,
        List<NegationNotAfter> negationNotAfter,
        List<String> replyNegationWords,
        NonMealRequest nonMealRequest,
        List<String> allergyNegations,
        List<NegationNotAfter> negationNotBefore,
        List<String> negationSuffixes,
        List<String> negationSuffixEnds,
        List<Diet> diets,
        int dietFewMenus,
        String dietFewNotice,
        String dietDataNotice,
        String latinNotice,
        List<PreferenceSubtype> preferenceSubtypes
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
        nutritionClaimWords = nutritionClaimWords == null ? List.of() : nutritionClaimWords;
        nutritionClaimDisclaimers = nutritionClaimDisclaimers == null ? List.of() : nutritionClaimDisclaimers;
        timingPhrasePatterns = timingPhrasePatterns == null ? List.of() : timingPhrasePatterns;
        negationNotAfter = negationNotAfter == null ? List.of() : negationNotAfter;
        replyNegationWords = replyNegationWords == null ? List.of() : replyNegationWords;
        allergyNegations = allergyNegations == null ? List.of() : allergyNegations;
        negationNotBefore = negationNotBefore == null ? List.of() : negationNotBefore;
        negationSuffixes = negationSuffixes == null ? List.of() : negationSuffixes;
        negationSuffixEnds = negationSuffixEnds == null ? List.of() : negationSuffixEnds;
        diets = diets == null ? List.of() : diets;
        dietFewNotice = dietFewNotice == null ? "" : dietFewNotice;
        dietDataNotice = dietDataNotice == null ? "" : dietDataNotice;
        latinNotice = latinNotice == null ? "" : latinNotice;
        preferenceSubtypes = preferenceSubtypes == null ? List.of() : preferenceSubtypes;
        nonMealRequest = nonMealRequest == null ? new NonMealRequest(null, null, null) : nonMealRequest;
        for (String regex : timingPhrasePatterns) {
            try {
                Pattern.compile(regex);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("app.ai-recommend.timing-phrase-patterns: invalid regex '"
                        + regex + "' (" + e.getDescription() + ")", e);
            }
        }
        // pattern ที่ compile ไม่ได้ = config ผิด → แอปล้มตอนโหลด (บอกหัวข้อและ pattern)
        if (unsupported != null) {
            unsupported.forEach((key, u) -> {
                for (String regex : u.patterns()) {
                    try {
                        Pattern.compile(regex);
                    } catch (PatternSyntaxException e) {
                        throw new IllegalArgumentException("app.ai-recommend.unsupported." + key + ".patterns: invalid regex '"
                                + regex + "' (" + e.getDescription() + ")", e);
                    }
                }
            });
        }
    }

    /**
     * ประเภทย่อยของความชอบ (เช่น "แกง" ใน soup_curry ที่รวม ต้ม/แกง/ซุป): ข้อความมีคำใน words (หลังลบ except — "พริกแกง")
     * และไม่มี unless-words ("ต้ม") → คัดจากเมนูที่ตรงประเภทย่อยก่อน (tag ใน tags หรือชื่อเมนูสั้นมีคำใน name-words);
     * ไม่มีเมนูที่ตรงเงื่อนไขอื่นด้วย → ใช้ทั้งความชอบ + แจ้ง fallback-notice
     */
    public record PreferenceSubtype(String key, String preference, List<String> words, List<String> except,
                                    List<String> unlessWords, List<String> tags, List<String> nameWords, String fallbackNotice) {
        public PreferenceSubtype {
            words = words == null ? List.of() : words;
            except = except == null ? List.of() : except;
            unlessWords = unlessWords == null ? List.of() : unlessWords;
            tags = tags == null ? List.of() : tags;
            nameWords = nameWords == null ? List.of() : nameWords;
            fallbackNotice = fallbackNotice == null ? "" : fallbackNotice;
        }
    }

    /** ชื่อเมนูที่มีคำของความชอบ key แต่ไม่ใช่ความชอบนั้น (เช่น sweet ← ขนมจีน) */
    public record PreferenceNameException(String key, List<String> except) {
        public PreferenceNameException {
            except = except == null ? List.of() : except;
        }
    }

    /** คำปฏิเสธ prefix ไม่นับเมื่อข้อความก่อนหน้าลงท้ายด้วยคำใน words (เช่น เบื่อ ← "ไม่เบื่อ", "ไม่เคยเบื่อ") */
    /**
     * อาหารตามหลักการกิน (มังสวิรัติ / เจ): words/patterns = คำในข้อความ, exclude-words/except = วัตถุดิบที่ห้าม (หลังลบ except),
     * includes = key ของ diet อื่นที่ห้ามด้วย (เจ ⊃ มังสวิรัติ), exclude-names = ชื่อเมนูสั้นที่ตัด (ข้อมูลวัตถุดิบไม่ครบ)
     */
    public record Diet(String key, String label, List<String> words, List<String> patterns, List<String> includes,
                       List<String> excludeWords, List<String> except, List<String> excludeNames) {
        public Diet {
            words = words == null ? List.of() : words;
            patterns = patterns == null ? List.of() : patterns;
            includes = includes == null ? List.of() : includes;
            excludeWords = excludeWords == null ? List.of() : excludeWords;
            except = except == null ? List.of() : except;
            excludeNames = excludeNames == null ? List.of() : excludeNames;
        }
    }

    public record NegationNotAfter(String prefix, List<String> words) {
        public NegationNotAfter {
            words = words == null ? List.of() : words;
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

    /**
     * คำขอเมนูที่ไม่ใช่มื้ออาหาร (ใช้เมื่อ app.non-meal.exclude=true): ขอประเภทใน categories หรือปลดล็อกประเภทใน allowed
     * → ตอบ reply ไม่แสดงเมนู
     */
    public record NonMealRequest(List<String> categories, List<String> allowed, String reply) {
        public NonMealRequest {
            categories = categories == null ? List.of() : List.copyOf(categories);
            allowed = allowed == null ? List.of() : List.copyOf(allowed);
            reply = reply == null || reply.isBlank() ? "ระบบแนะนำเฉพาะเมนูอาหาร ลองบอกว่าอยากกินอาหารแบบไหนดูนะ" : reply;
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

    /**
     * สิ่งที่ยังทำไม่ได้: ข้อความมีคำใน words (contains) หรือตรง patterns (regex, find) → แจ้งผู้ใช้.
     * patterns ใช้กับคำสั้นที่อยู่ข้างในคำอื่นได้ เช่น "งบ" ใน "ท้องบ้าง", "แคล" ใน "แคลเซียม". ไม่ระบุ = ว่าง
     */
    public record Unsupported(String label, List<String> words, List<String> patterns, String reply) {
        private static final Map<String, Pattern> COMPILED = new ConcurrentHashMap<>();

        public Unsupported {
            words = words == null ? List.of() : List.copyOf(words);
            patterns = patterns == null ? List.of() : List.copyOf(patterns);
        }

        /** ใช้ทั้งตอนแปลงข้อความผู้ใช้ (ConditionParser) และตอนดูว่าคำตอบบอกผู้ใช้แล้วหรือยัง (AiAnswerWriter) */
        public boolean matches(String text) {
            if (text == null || text.isEmpty()) return false;
            return words.stream().anyMatch(text::contains)
                    || patterns.stream().anyMatch(p -> COMPILED.computeIfAbsent(p, Pattern::compile).matcher(text).find());
        }
    }
}
