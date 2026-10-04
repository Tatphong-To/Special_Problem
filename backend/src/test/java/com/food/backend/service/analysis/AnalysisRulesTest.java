package com.food.backend.service.analysis;

import com.food.backend.config.AnalysisProperties;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.service.analysis.AnalysisRules.ScoreInput;
import com.food.backend.service.analysis.AnalysisRules.Scores;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** กฎคำนวณจากไฟล์ analysis-rules.yml จริง (ค่าเริ่มต้นตามสเปก) */
public class AnalysisRulesTest {

    public static AnalysisProperties loadProps() {
        return load();
    }

    static AnalysisProperties load() {
        try {
            var env = new StandardEnvironment();
            new YamlPropertySourceLoader().load("rules", new ClassPathResource("analysis-rules.yml"))
                    .forEach(env.getPropertySources()::addLast);
            return new Binder(ConfigurationPropertySources.get(env)).bind("app.analysis", AnalysisProperties.class).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static final AnalysisRules RULES = new AnalysisRules(load());

    private static Map<String, String> answers(String snack, String drink, String seasoning, String breakfast,
                                               String onTime, String grazing) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("snack", snack);
        m.put("sweet_drink", drink);
        m.put("extra_seasoning", seasoning);
        m.put("breakfast", breakfast);
        m.put("on_time", onTime);
        m.put("grazing", grazing);
        return m;
    }

    private static String bmiCat(String kg, String cm) {
        return RULES.bmi(new BigDecimal(kg), new BigDecimal(cm)).category();
    }

    private static String bmiVal(String kg, String cm) {
        return RULES.bmi(new BigDecimal(kg), new BigDecimal(cm)).value().toPlainString();
    }

    @Test
    void bmiValueAndAsianCategoriesAtBoundaries() {
        // ส่วนสูง 200 ซม. → 4 ม.² : BMI = กก. / 4
        assertThat(bmiVal("73.6", "200")).isEqualTo("18.4");
        assertThat(bmiCat("73.6", "200")).isEqualTo("น้ำหนักน้อย");
        assertThat(bmiVal("74", "200")).isEqualTo("18.5");
        assertThat(bmiCat("74", "200")).isEqualTo("ปกติ");
        assertThat(bmiCat("73.8", "200")).isEqualTo("ปกติ");          // 18.45 → ปัด 18.5
        assertThat(bmiCat("91.6", "200")).isEqualTo("ปกติ");          // 22.9
        assertThat(bmiCat("92", "200")).isEqualTo("น้ำหนักเกิน");      // 23.0
        assertThat(bmiCat("99.6", "200")).isEqualTo("น้ำหนักเกิน");    // 24.9
        assertThat(bmiCat("100", "200")).isEqualTo("อ้วนระดับ 1");     // 25.0
        assertThat(bmiCat("119.6", "200")).isEqualTo("อ้วนระดับ 1");   // 29.9
        assertThat(bmiCat("120", "200")).isEqualTo("อ้วนระดับ 2");     // 30.0
        assertThat(bmiVal("55", "160")).isEqualTo("21.5");             // 55 / 2.56 = 21.48
    }

    @Test
    void scoresFollowRules() {
        Scores s = RULES.score(new ScoreInput(Set.of("protein", "carb", "mineral", "vitamin"), 3, 1, 1, 1,
                answers("once", "1", "some", "yes", "yes", "some")));
        assertThat(s.beneficial()).isEqualTo(4 * 4 + 5);       // 4 หมู่ + ผักและผลไม้
        assertThat(s.limit()).isEqualTo(25 - 5 - 4 - 4);         // ทอด 1, แปรรูป 1, ขนม 1 ครั้ง
        assertThat(s.sweetFatSalt()).isEqualTo(25 - 3 - 5 - 4);  // ของหวาน 1, หวาน 1 แก้ว, เครื่องปรุงบางมื้อ
        assertThat(s.pattern()).isEqualTo(8 + 7 + 3 + 4);        // เช้า, ตรงเวลา, จุบจิบบ้าง, ≥ 2 มื้อ
        assertThat(s.total()).isEqualTo(68);
        assertThat(RULES.level(s.total()).code()).isEqualTo("GOOD");
    }

    @Test
    void scoresAreClampedBetweenZeroAndMax() {
        Scores worst = RULES.score(new ScoreInput(Set.of(), 1, 6, 3, 3, answers("two_plus", "two_plus", "every", "no", "irregular", "often")));
        assertThat(worst.beneficial()).isZero();
        assertThat(worst.limit()).isZero();          // 25 - 30 - 12 - 8
        assertThat(worst.sweetFatSalt()).isZero();   // 25 - 9 - 10 - 8
        assertThat(worst.pattern()).isZero();        // 1 มื้อ
        Scores best = RULES.score(new ScoreInput(Set.of("protein", "carb", "mineral", "vitamin", "fat"), 2, 0, 0, 0,
                answers("none", "0", "never", "yes", "yes", "no")));
        assertThat(best).isEqualTo(new Scores(25, 25, 25, 25));   // 20 + 5, 8 + 7 + 6 + 4
        assertThat(RULES.level(best.total()).label()).isEqualTo("ทำได้ดีมาก");
    }

    @Test
    void levelBoundaries() {
        assertThat(RULES.level(80).code()).isEqualTo("EXCELLENT");
        assertThat(RULES.level(79).code()).isEqualTo("GOOD");
        assertThat(RULES.level(60).code()).isEqualTo("GOOD");
        assertThat(RULES.level(59).code()).isEqualTo("FAIR");
        assertThat(RULES.level(40).code()).isEqualTo("FAIR");
        assertThat(RULES.level(39).code()).isEqualTo("IMPROVE");
        assertThat(RULES.level(0).tone()).isEqualTo("bad");
        assertThat(RULES.level(40).tone()).isEqualTo("warn");
    }

    @Test
    void mealSlotsByThaiTime() {
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T05:00:00+07:00")).label()).isEqualTo("มื้อเช้า");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T10:59:59+07:00")).label()).isEqualTo("มื้อเช้า");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T11:00:00+07:00")).label()).isEqualTo("มื้อกลางวัน");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T14:59:00+07:00")).label()).isEqualTo("มื้อกลางวัน");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T15:00:00+07:00")).label()).isEqualTo("มื้อเย็น");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T20:59:00+07:00")).label()).isEqualTo("มื้อเย็น");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T21:00:00+07:00")).label()).isEqualTo("มื้อดึก");
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T04:59:00+07:00")).label()).isEqualTo("มื้อดึก");
        // เวลา UTC แปลงเป็นเวลาไทยก่อน: 01:30Z = 08:30 ไทย
        assertThat(RULES.mealSlot(OffsetDateTime.parse("2026-10-04T01:30:00Z")).key()).isEqualTo("breakfast");
    }

    @Test
    void answersMustBeCompleteAndKnown() {
        assertThat(RULES.validateAnswers(answers("none", "0", "never", "yes", "yes", "no"))).hasSize(6);
        var missing = answers("none", "0", "never", "yes", "yes", null);
        assertThatThrownBy(() -> RULES.validateAnswers(missing)).isInstanceOf(FieldValidationException.class);
        var unknown = answers("none", "0", "never", "yes", "yes", "sometimes");
        assertThatThrownBy(() -> RULES.validateAnswers(unknown)).isInstanceOf(FieldValidationException.class);
    }

    @Test
    void missingGroupsInConfigOrder() {
        assertThat(RULES.missing(Set.of("carb", "protein"))).containsExactly("mineral", "vitamin", "fat");
        assertThat(RULES.ordered(Set.of("fat", "protein", "x"))).containsExactly("protein", "fat");
    }
}
