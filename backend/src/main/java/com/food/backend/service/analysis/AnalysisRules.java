package com.food.backend.service.analysis;

import com.food.backend.config.AnalysisProperties;
import com.food.backend.config.AnalysisProperties.FoodGroup;
import com.food.backend.config.AnalysisProperties.Level;
import com.food.backend.config.AnalysisProperties.MealSlot;
import com.food.backend.config.AnalysisProperties.Option;
import com.food.backend.config.AnalysisProperties.Question;
import com.food.backend.config.AnalysisProperties.Slot;
import com.food.backend.exception.FieldValidationException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * กฎคำนวณที่ไม่พึ่ง DB (deterministic): BMI + ระดับ, คะแนน 4 ด้าน, ระดับคะแนนรวม, ชื่อมื้อ, ตรวจคำตอบแบบสอบถาม.
 * ค่าทั้งหมดมาจาก analysis-rules.yml
 */
@Component
public class AnalysisRules {

    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");

    /** ข้อมูลของวันที่ใช้คิดคะแนน */
    public record ScoreInput(Set<String> presentGroups, int mealCount, int friedMenus, int processedMenus,
                             int dessertMenus, Map<String, String> answers) {
    }

    public record Scores(int beneficial, int limit, int sweetFatSalt, int pattern) {
        public int total() {
            return beneficial + limit + sweetFatSalt + pattern;
        }
    }

    /** tone = สีป้าย (good / warn / bad) จาก bmi-categories */
    public record Bmi(BigDecimal value, String category, String tone) {
    }

    private final AnalysisProperties props;

    public AnalysisRules(AnalysisProperties props) {
        this.props = props;
    }

    public AnalysisProperties props() {
        return props;
    }

    // ---------------- หมู่อาหาร ----------------

    public List<FoodGroup> foodGroups() {
        return props.foodGroups();
    }

    /** เรียงตามลำดับใน config + ตัด key ที่ไม่รู้จัก */
    public List<String> ordered(Collection<String> groups) {
        return props.foodGroups().stream().map(FoodGroup::key).filter(groups::contains).toList();
    }

    public List<String> missing(Collection<String> present) {
        return props.foodGroups().stream().map(FoodGroup::key).filter(k -> !present.contains(k)).toList();
    }

    // ---------------- BMI ----------------

    /** BMI = กก. / ม.² ปัด 1 ตำแหน่ง (HALF_UP) แล้วจัดระดับจากค่าที่ปัดแล้ว (ตรงกับตัวเลขที่ผู้ใช้เห็น) */
    public Bmi bmi(BigDecimal weightKg, BigDecimal heightCm) {
        BigDecimal m = heightCm.divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP);
        BigDecimal value = weightKg.divide(m.multiply(m), 1, RoundingMode.HALF_UP);
        for (var c : props.bmiCategories()) {
            if (c.below() == null || value.compareTo(BigDecimal.valueOf(c.below())) < 0) {
                return new Bmi(value, c.label(), c.tone());
            }
        }
        throw new IllegalStateException("bmi-categories ต้องมีระดับสุดท้ายที่ไม่มี below");
    }

    /** BMI จากข้อมูลในโปรไฟล์ — ไม่มีน้ำหนักหรือส่วนสูง (หรือ ≤ 0) → null */
    public Bmi bmiOrNull(BigDecimal weightKg, BigDecimal heightCm) {
        if (weightKg == null || heightCm == null || weightKg.signum() <= 0 || heightCm.signum() <= 0) return null;
        return bmi(weightKg, heightCm);
    }

    /** เกณฑ์ BMI ทั้งหมด (ให้หน้าเว็บจัดระดับค่าที่คำนวณขณะพิมพ์ได้ตรงกับ backend โดยไม่ต้องเขียนเกณฑ์ซ้ำ) */
    public List<AnalysisProperties.BmiCategory> bmiScale() {
        return props.bmiCategories();
    }

    // ---------------- คะแนน ----------------

    public Scores score(ScoreInput in) {
        var s = props.scoring();
        int max = s.maxPerCategory();
        Map<String, Integer> fromAnswers = answerPoints(in.answers());

        int beneficial = in.presentGroups().size() * s.beneficial().perGroup()
                + (in.presentGroups().contains("mineral") && in.presentGroups().contains("vitamin")
                ? s.beneficial().vegAndFruitBonus() : 0);
        int limit = max - in.friedMenus() * s.limit().perFriedMenu() - in.processedMenus() * s.limit().perProcessedMenu()
                + fromAnswers.getOrDefault(AnalysisProperties.LIMIT, 0);
        int sweet = max - in.dessertMenus() * s.sweetFatSalt().perDessertMenu()
                + fromAnswers.getOrDefault(AnalysisProperties.SWEET_FAT_SALT, 0);
        int pattern = fromAnswers.getOrDefault(AnalysisProperties.PATTERN, 0)
                + (in.mealCount() >= s.pattern().minMeals() ? s.pattern().minMealsPoints() : 0);
        return new Scores(clamp(beneficial, max), clamp(limit, max), clamp(sweet, max), clamp(pattern, max));
    }

    /** ระดับแรกที่ total >= min */
    public Level level(int total) {
        return props.levels().stream().filter(l -> total >= l.min()).findFirst()
                .orElse(props.levels().get(props.levels().size() - 1));
    }

    public Level levelByCode(String code) {
        return props.levels().stream().filter(l -> l.code().equals(code)).findFirst().orElse(null);
    }

    private Map<String, Integer> answerPoints(Map<String, String> answers) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Question q : props.questions()) {
            String value = answers == null ? null : answers.get(q.key());
            q.options().stream().filter(o -> o.value().equals(value)).findFirst()
                    .ifPresent(o -> out.merge(q.category(), o.points(), Integer::sum));
        }
        return out;
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(max, v));
    }

    // ---------------- แบบสอบถาม ----------------

    /** ต้องตอบครบทุกข้อด้วยค่าที่อยู่ใน config — คืน map เรียงตามคำถาม (ตัด key อื่นทิ้ง) */
    public Map<String, String> validateAnswers(Map<String, String> answers) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Question q : props.questions()) {
            String v = answers == null ? null : answers.get(q.key());
            if (v == null || q.options().stream().map(Option::value).noneMatch(v::equals)) {
                throw new FieldValidationException("answers." + q.key(), "กรุณาตอบคำถาม: " + q.text());
            }
            out.put(q.key(), v);
        }
        return out;
    }

    /** ป้ายคำตอบสำหรับส่งให้ LLM: ข้อความคำถาม → ป้ายตัวเลือก */
    public Map<String, String> answerLabels(Map<String, String> answers) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Question q : props.questions()) {
            String v = answers == null ? null : answers.get(q.key());
            q.options().stream().filter(o -> o.value().equals(v)).findFirst()
                    .ifPresent(o -> out.put(q.text(), o.label()));
        }
        return out;
    }

    // ---------------- มื้อ ----------------

    /** ชื่อมื้อตามเวลาที่กดถูกใจ (เวลาไทย) */
    public Slot mealSlot(OffsetDateTime likedAt) {
        LocalTime t = likedAt.atZoneSameInstant(ZONE).toLocalTime().withSecond(0).withNano(0);
        for (MealSlot s : props.mealSlots()) {
            LocalTime from = LocalTime.parse(s.from());
            LocalTime to = LocalTime.parse(s.to());
            if (!t.isBefore(from) && !t.isAfter(to)) {
                return new Slot(s.key(), s.label());
            }
        }
        return props.defaultMealSlot();
    }

    /** ทุกมื้อตามลำดับ (มื้อในช่วงเวลา แล้วมื้อ default) — ตัวเลือกในหน้าตรวจสอบเมนู */
    public List<Slot> slots() {
        List<Slot> out = new java.util.ArrayList<>(props.mealSlots().stream().map(s -> new Slot(s.key(), s.label())).toList());
        out.add(props.defaultMealSlot());
        return out;
    }

    public boolean isSlot(String key) {
        return key != null && slots().stream().anyMatch(s -> s.key().equals(key));
    }

    /** ลำดับมื้อสำหรับเรียงรายการ (ไม่รู้จัก → ท้ายสุด) */
    public int slotOrder(String key) {
        List<Slot> all = slots();
        for (int i = 0; i < all.size(); i++) if (all.get(i).key().equals(key)) return i;
        return all.size();
    }

    public String mealSlotLabel(String key) {
        return props.mealSlots().stream().filter(s -> s.key().equals(key)).map(MealSlot::label).findFirst()
                .orElse(props.defaultMealSlot().label());
    }
}
