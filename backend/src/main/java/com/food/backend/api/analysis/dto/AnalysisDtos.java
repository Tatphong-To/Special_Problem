package com.food.backend.api.analysis.dto;

import com.food.backend.api.account.dto.ProfileFields;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTO ของ /api/analyses/* — ค่าที่ไม่มีข้อมูล = null (หน้าเว็บซ่อน/แสดง "-") */
public final class AnalysisDtos {

    private AnalysisDtos() {
    }

    // ---------------- request ----------------

    /** ช่วงค่าเดียวกับหน้าโปรไฟล์ (ProfileFields) แต่ต้องกรอกครบ; gender เพิ่ม other */
    public record CreateAnalysisRequest(
            @NotNull(message = "กรุณาเลือกวันที่") LocalDate date,
            @NotNull(message = "กรุณากรอกน้ำหนัก")
            @DecimalMin(value = "20.0", message = ProfileFields.WEIGHT_RULE)
            @DecimalMax(value = "300.0", message = ProfileFields.WEIGHT_RULE)
            @Digits(integer = 3, fraction = 1, message = ProfileFields.WEIGHT_RULE) BigDecimal weightKg,
            @NotNull(message = "กรุณากรอกส่วนสูง")
            @DecimalMin(value = "50.0", message = ProfileFields.HEIGHT_RULE)
            @DecimalMax(value = "250.0", message = ProfileFields.HEIGHT_RULE)
            @Digits(integer = 3, fraction = 1, message = ProfileFields.HEIGHT_RULE) BigDecimal heightCm,
            @NotNull(message = "กรุณากรอกอายุ")
            @Min(value = 1, message = ProfileFields.AGE_RULE) @Max(value = 120, message = ProfileFields.AGE_RULE) Integer age,
            @NotNull(message = "กรุณาเลือกเพศ")
            @Pattern(regexp = "male|female|other", message = "กรุณาเลือกเพศ") String gender,
            Map<String, String> answers
    ) {
    }

    /** เพิ่มเมนูที่กิน (หน้าตรวจสอบเมนู) — mealSlot = key ของมื้อจาก config */
    public record AddMealRequest(
            @NotNull(message = "กรุณาเลือกวันที่") LocalDate date,
            @NotNull(message = "กรุณาเลือกเมนู") UUID recipeId,
            @NotNull(message = "กรุณาเลือกมื้อ") String mealSlot
    ) {
    }

    /** เปลี่ยนมื้อ และ/หรือ คืนรายการที่ลบ (excluded=false = เลิกทำ) — null = ไม่เปลี่ยน */
    public record UpdateMealRequest(String mealSlot, Boolean excluded) {
    }

    // ---------------- shared ----------------

    public record GroupInfo(String key, String label, String example) {
    }

    public record GroupMark(String key, String label, boolean present) {
    }

    public record LevelInfo(String code, String label, String tone) {
    }

    public record OptionInfo(String value, String label) {
    }

    public record SlotInfo(String key, String label) {
    }

    public record QuestionInfo(String key, String text, List<OptionInfo> options) {
    }

    // ---------------- responses ----------------

    /** ข้อมูลที่หน้าเว็บใช้วาด (หมู่อาหาร แบบสอบถาม ช่วงวันที่เลือกได้) */
    public record AnalysisConfig(List<GroupInfo> foodGroups, List<QuestionInfo> questions, LocalDate today,
                                 int reviewDays, int dailyLimit, List<SlotInfo> mealSlots, int manualMealsPerDay) {
    }

    /**
     * id = รายการที่ใช้แก้ (PATCH/DELETE); source = LIKE (ถูกใจ) / MANUAL (เพิ่มเอง);
     * likedAt = เวลาที่กดถูกใจ / เวลาที่เพิ่ม
     */
    public record ReviewItem(UUID id, String source, UUID recipeId, String name, String menuName, String imageUrl,
                             OffsetDateTime likedAt, String mealSlot, String mealLabel, List<String> foodGroups) {
    }

    /** complete = ครบ 5 หมู่; message = ข้อความแจ้งเตือน/ชมเชย (ไม่มีรายการ → null) */
    public record Overview(List<GroupMark> groups, List<String> missing, boolean complete, String message) {
    }

    /** currentSlot = มื้อตามเวลาตอนนี้ (ค่าเริ่มต้นตอนเพิ่มเมนู); manualCount/manualLimit = เมนูที่เพิ่มเองของวันนั้น */
    public record Review(LocalDate date, boolean today, int count, List<ReviewItem> items, Overview overview,
                         String currentSlot, int manualCount, int manualLimit) {
    }

    public record Created(UUID id) {
    }

    /** step 0-3 (1 หมู่อาหาร, 2 ความเสี่ยง, 3 สรุปผล) */
    public record Status(UUID id, String status, int step, String failureReason) {
    }

    public record LatestResult(UUID id, LocalDate date, int totalScore, int maxScore, LevelInfo level) {
    }

    /** latest = ผลล่าสุดที่เสร็จ (ไม่มี → null); delta = เทียบครั้งก่อน (ครั้งแรก → null); todayCount = รายการมื้อวันนี้ (หลังแก้) */
    public record LatestSummary(LatestResult latest, Integer delta, int todayCount) {
    }

    public record PersonInfo(BigDecimal weightKg, BigDecimal heightCm, int age, String gender, String genderLabel,
                             BigDecimal bmi, String bmiCategory) {
    }

    public record ScoreInfo(String key, String label, String icon, int score, int max) {
    }

    public record Scores(List<ScoreInfo> categories, int total, int maxTotal, LevelInfo level) {
    }

    public record Meal(UUID recipeId, String name, String mealLabel, List<String> foodGroups) {
    }

    public record RecommendedMenu(UUID id, String name, String menuName, String imageUrl, String calories) {
    }

    public record Result(UUID id, LocalDate date, String status, PersonInfo person, List<GroupMark> foodGroups,
                         List<String> missing, boolean complete, Scores scores, String advice, String adviceSource,
                         List<Meal> meals, List<RecommendedMenu> recommendations, OffsetDateTime createdAt) {
    }
}
