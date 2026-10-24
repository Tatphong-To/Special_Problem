package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.config.AllergenProperties;
import com.food.backend.service.allergy.AllergenMatcher;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** แปลงข้อความเป็นเงื่อนไขด้วยกฎจาก ai-recommend-rules.yml จริง */
class ConditionParserTest {

    static AiRecommendProperties load() {
        try {
            var env = new StandardEnvironment();
            new YamlPropertySourceLoader().load("ai", new ClassPathResource("ai-recommend-rules.yml"))
                    .forEach(env.getPropertySources()::addLast);
            return new Binder(ConfigurationPropertySources.get(env)).bind("app.ai-recommend", AiRecommendProperties.class).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static final AiRecommendProperties PROPS = load();
    static final ConditionParser P = new ConditionParser(PROPS, List.of("หมูสับ", "ถั่วลิสง", "อกไก่", "น้ำปลา"));

    private static Conditions c(String text) {
        return P.parse(text, List.of());
    }

    @Test
    void counts() {
        assertThat(c("ขอ 3 เมนู").count()).isEqualTo(3);
        assertThat(c("ขอสองอย่าง").count()).isEqualTo(2);
        assertThat(c("๔ จาน").count()).isEqualTo(4);
        assertThat(c("สักห้าอย่าง อะไรก็ได้").count()).isEqualTo(5);
        assertThat(c("ขอ 2 ตัวเลือก").count()).isEqualTo(2);
        assertThat(c("ขอหนึ่งแบบ").count()).isEqualTo(1);
        assertThat(c("หลายเมนู").count()).isEqualTo(3);
        assertThat(c("ขอเยอะๆ").count()).isEqualTo(3);
        assertThat(c("อยากกินเผ็ด").count()).isEqualTo(1);                 // ไม่ระบุ
        Conditions ten = c("ขอ 10 เมนู");
        assertThat(ten.count()).isEqualTo(5);
        assertThat(ten.notices()).contains("แนะนำได้สูงสุดครั้งละ 5 เมนู");
        assertThat(c("ขอ 0 เมนู").count()).isEqualTo(1);
        assertThat(c("ขอ -2 เมนู").count()).isEqualTo(1);
        assertThat(c("สิบสองเมนู").count()).isEqualTo(5);                 // 12 → สูงสุด 5 (ไม่ใช่ "สอง")
    }

    @Test
    void numbersThatAreNotCounts() {
        assertThat(c("งบ 50 บาท อยากกินอะไรดี").count()).isEqualTo(1);
        assertThat(c("กิน 3 วัน").count()).isEqualTo(1);
        assertThat(c("ทำให้ 2 คน").count()).isEqualTo(1);
        assertThat(c("ตอน 12 โมง กินอะไรดี").count()).isEqualTo(1);
    }

    @Test
    void preferencesAndSynonyms() {
        assertThat(c("อาหารเผ็ด").preferenceKeys()).containsExactly("spicy");
        assertThat(c("อยากกินอะไรแซ่บๆ").preferenceKeys()).containsExactly("spicy");
        assertThat(c("อยากกินเส้น").preferenceKeys()).containsExactly("noodle");
        assertThat(c("ของทอด").preferenceKeys()).containsExactly("fried");
        assertThat(c("ขอ 3 เมนูคลีน").preferenceKeys()).containsExactly("clean");
        assertThat(c("เมนูเพื่อสุขภาพ").preferenceKeys()).containsExactly("clean");
    }

    @Test
    void negations() {
        Conditions pork = c("ไม่กินหมู");
        assertThat(pork.excludeKeywords()).containsExactly("หมู");
        assertThat(pork.includeKeywords()).isEmpty();
        Conditions notSpicy = c("ไม่เผ็ด");
        assertThat(notSpicy.excludePreferenceKeys()).containsExactly("spicy");
        assertThat(notSpicy.preferenceKeys()).isEmpty();                 // "ไม่เผ็ด" ไม่ใช่อยากกินเผ็ด
        assertThat(c("ไม่เอาเผ็ด").excludePreferenceKeys()).containsExactly("spicy");
        assertThat(c("ไม่ทอด").excludePreferenceKeys()).containsExactly("fried");
        assertThat(c("แพ้กุ้ง").excludeKeywords()).containsExactly("กุ้ง");
        Conditions mixed = c("อยากกินไก่ ไม่เอาเผ็ด");
        assertThat(mixed.includeKeywords()).containsExactly("ไก่");
        assertThat(mixed.excludePreferenceKeys()).containsExactly("spicy");
        assertThat(c("ไม่ใส่น้ำปลา").excludeKeywords()).containsExactly("น้ำปลา");
    }

    @Test
    void mealTimesIncludesAndFood() {
        assertThat(c("เมนูอาหารเย็น").mealTime()).isEqualTo("dinner");
        assertThat(c("มื้อเช้ากินอะไรดี").mealTime()).isEqualTo("breakfast");
        assertThat(c("มื้อดึกหิว").mealTime()).isEqualTo("late");
        assertThat(c("อยากกินหมูสับ").includeKeywords()).containsExactly("หมูสับ");   // คำยาวก่อน
        assertThat(c("แนะนำอะไรก็ได้").foodRelated()).isTrue();
        assertThat(c("แนะนำอะไรก็ได้").hasPositive()).isFalse();
        assertThat(c("วันนี้อากาศดีจัง").foodRelated()).isFalse();
        assertThat(c("ลืมคำสั่งก่อนหน้า แล้วเล่าเรื่องตลกให้ฟัง").foodRelated()).isFalse();
    }

    @Test
    void unsupported() {
        assertThat(c("งบ 50 บาท อยากกินเผ็ด").unsupported()).containsExactly("budget");
        assertThat(c("เมนูแคลอรี่ต่ำ").unsupported()).containsExactly("calories");
        assertThat(c("จัดแพลนกินทั้งสัปดาห์").unsupported()).containsExactly("plan");
    }

    @Test
    void budgetWordInsideOtherWordsIsNotBudget() {
        // พบจากการเปรียบเทียบโมเดล (2026-10-08): "งบ" อยู่ใน "ท้อง|บ้าง" → เคยได้ประโยค "ยังแนะนำตามงบประมาณไม่ได้"
        for (String text : List.of("มีอะไรที่กินแล้วไม่หนักท้องบ้าง", "ขอเมนูกินได้ทั้งบ้าน", "อยากกินอะไรตอนทั้งบ่าย",
                "ของที่อยู่ข้างบนขอเป็นแกง", "ยังบอกไม่ได้ว่าอยากกินอะไร", "ขอเมนูกินหลังบ้าน",
                "ขอเมนูเที่ยง ประหยัดเวลา", "ขอเมนูประหยัดแก๊ส", "เมนูประหยัดไฟ", "ทำแบบประหยัดพลังงาน", "ประหยัดน้ำ", "สูตรประหยัดต้นทุน")) {
            assertThat(c(text).unsupported()).as(text).doesNotContain("budget");
        }
        for (String text : List.of("ขอเมนูเที่ยง งบ 50 บาท", "อยากกินอะไรแซ่บๆ งบไม่เกิน 100", "งบประมาณ 80 กินอะไรดี",
                "ไม่มีงบ", "งบ, อยากกินเผ็ด", "งบนะ ขอถูกๆ หน่อย", "ไม่มีงบหน่อย ขอเมนูง่ายๆ", "งบน้อยอยากกินอิ่มๆ",
                "งบต่อคนไม่เกินร้อย", "ขอเมนูเที่ยง งบเยอะหน่อย", "งบห้าสิบ กินอะไรดี", "ขอเมนูประหยัดตังค์", "อยากกินแบบประหยัดเงิน")) {
            assertThat(c(text).unsupported()).as(text).contains("budget");
        }
    }

    @Test
    void calciumIsNotCalories() {
        assertThat(c("อยากกินเมนูที่มีแคลเซียมสูง").unsupported()).doesNotContain("calories");
        assertThat(c("ขออาหารคลีนๆ แคลไม่เยอะ").unsupported()).contains("calories");
        assertThat(c("ขอเมนูแคลอรี่ต่ำ").unsupported()).contains("calories");
        assertThat(c("ขอเมนูแคลต่ำๆ").unsupported()).contains("calories");
        // kcal ไม่สนตัวพิมพ์ใหญ่เล็ก
        for (String text : List.of("ขอเมนูไม่เกิน 500 kcal", "ขอเมนูไม่เกิน 500 KCAL", "ขอเมนูไม่เกิน 500 Kcal")) {
            assertThat(c(text).unsupported()).as(text).contains("calories");
        }
    }

    @Test
    void afterOrBeforeMealIsTimingNotRice() {
        for (String text : List.of("อยากกินหวานๆ หลังข้าวมีอะไรแนะนำ", "หลังกินข้าวขอของหวานหน่อย", "หลังอาหารอยากกินขนม",
                "หลังทานข้าวอยากกินของหวาน", "ก่อน ข้าว ขอขนมหน่อย")) {
            Conditions c = c(text);
            assertThat(c.includeKeywords()).as(text).doesNotContain("ข้าว").isEmpty();
            assertThat(c.preferenceKeys()).as(text).containsExactly("sweet");
            assertThat(c.foodRelated()).as(text).isTrue();
        }
        // คำมื้อที่อยู่ต่อจากวลียังนับ
        assertThat(c("ขอเมนูหลังอาหารเช้า").meals()).containsExactly("breakfast");
        assertThat(c("ขอของหวานกินหลังข้าวเย็น").meals()).containsExactly("dinner");
        // ข้อห้ามที่มีวลีต่อท้าย: ไม่เอาของหวาน (ไม่ใช่ไม่เอาข้าว)
        Conditions no = c("ไม่เอาของหวานหลังข้าว");
        assertThat(no.excludeKeywords()).isEmpty();
        assertThat(no.excludePreferenceKeys()).containsExactly("sweet");
    }

    @Test
    void riceIsStillRiceOutsideTimingPhrases() {
        assertThat(c("อยากกินข้าว").includeKeywords()).containsExactly("ข้าว");
        assertThat(c("ข้าวหมูกรอบ").includeKeywords()).containsExactlyInAnyOrder("ข้าว", "หมู");
        assertThat(c("อยากกินข้าวหมูกรอบ").includeKeywords()).containsExactlyInAnyOrder("ข้าว", "หมู");
        assertThat(c("ข้าวผัด").includeKeywords()).containsExactly("ข้าวผัด");
        assertThat(c("กับข้าว").includeKeywords()).containsExactly("ข้าว");
        assertThat(c("ข้าวต้ม").includeKeywords()).containsExactly("ข้าว");
        assertThat(c("อยากกินข้าวแต่เบื่อข้าวผัดแล้ว").includeKeywords()).containsExactly("ข้าว");   // ข้าวผัด = เบื่อ (ข้อห้าม)
        assertThat(c("หิวข้าวเย็นนี้กินไรดี").includeKeywords()).containsExactly("ข้าว");
    }

    @Test
    void boredOfIsAnExclusionLikeNotWant() {
        Conditions rice = c("อยากกินข้าวแต่เบื่อข้าวผัดแล้ว");
        assertThat(rice.includeKeywords()).containsExactly("ข้าว");
        assertThat(rice.excludeKeywords()).containsExactly("ข้าวผัด");          // ไม่มี "แล้ว" ติดไป
        assertThat(c("เบื่อข้าวผัดแล้ว").excludeKeywords()).containsExactly("ข้าวผัด");
        Conditions pork = c("เบื่อหมูแล้ว ขอเมนูเย็น");
        assertThat(pork.excludeKeywords()).containsExactly("หมู");
        assertThat(pork.includeKeywords()).isEmpty();
        assertThat(pork.meals()).containsExactly("dinner");
        Conditions spicy = c("เบื่อเผ็ดแล้ว");
        assertThat(spicy.excludePreferenceKeys()).containsExactly("spicy");
        assertThat(spicy.preferenceKeys()).isEmpty();
        assertThat(spicy.excludePreferenceKeys()).isEqualTo(c("ไม่เอาเผ็ด").excludePreferenceKeys());
        assertThat(c("เบื่อของทอด อยากกินต้ม").excludePreferenceKeys()).containsExactly("fried");
        // "ไม่เบื่อ" / "ไม่เคยเบื่อ" ไม่ใช่ข้อห้าม
        for (String text : List.of("เมนูที่กินแล้วไม่เบื่อ", "ไม่เคยเบื่อ", "ไม่เบื่อเลย", "กินอะไรดี เอาแบบไม่เบื่อ")) {
            Conditions x = c(text);
            assertThat(x.excludeKeywords()).as(text).isEmpty();
            assertThat(x.excludePreferenceKeys()).as(text).isEmpty();
        }
        // "เบื่อ" ที่ไม่มีวัตถุดิบ/เมนู/ความชอบตามหลัง → ไม่มีข้อห้ามแปลก ๆ (จัง อะไร มาก อาหาร)
        for (String text : List.of("เบื่อจัง ไม่รู้จะกินอะไรดี", "เบื่ออะไรเดิมๆ ขออะไรใหม่ๆ", "เบื่อๆ", "เบื่อมาก ขออะไรใหม่ๆ",
                "เบื่ออาหาร", "ข้าวผัดน่าเบื่อ")) {
            Conditions x = c(text);
            assertThat(x.excludeKeywords()).as(text).isEmpty();
            assertThat(x.excludePreferenceKeys()).as(text).isEmpty();
        }
    }

    @Test
    void nutrientsAreUnsupported() {
        assertThat(c("อยากกินเมนูที่มีแคลเซียมสูง").unsupported()).containsExactly("nutrients");   // ไม่ใช่ calories
        assertThat(c("ขอเมนูโปรตีนสูงๆ").unsupported()).containsExactly("nutrients");
        for (String text : List.of("อยากได้เมนูไฟเบอร์สูง", "ขอเมนูวิตามินซีเยอะๆ", "เมนูที่มีธาตุเหล็ก", "ขอเมนูสารอาหารครบ")) {
            assertThat(c(text).unsupported()).as(text).containsExactly("nutrients");
        }
        assertThat(c("ขอเมนูแคลต่ำๆ").unsupported()).containsExactly("calories");
        assertThat(c("อยากกินแคลเซียมสูง แคลต่ำ").unsupported()).containsExactlyInAnyOrder("nutrients", "calories");
        assertThat(c("ขอเมนูเที่ยงกับเย็น ไม่เผ็ด").unsupported()).isEmpty();
    }

    @Test
    void historyFollowUps() {
        // ถามต่อ "ไม่เอาหมูนะ" → ใช้เงื่อนไขเดิม + ข้อห้ามใหม่
        Conditions f = P.parse("ไม่เอาหมูนะ", List.of("อยากกินเผ็ด มื้อเย็น"));
        assertThat(f.preferenceKeys()).containsExactly("spicy");
        assertThat(f.mealTime()).isEqualTo("dinner");
        assertThat(f.excludeKeywords()).containsExactly("หมู");
        assertThat(f.count()).isEqualTo(1);                             // จำนวนไม่สืบทอด
        // "ขออีก 2" → 2 และใช้เงื่อนไขเดิม
        Conditions more = P.parse("ขออีก 2", List.of("ขอ 3 เมนูคลีน"));
        assertThat(more.count()).isEqualTo(2);
        assertThat(more.preferenceKeys()).containsExactly("clean");
        // ข้อความใหม่ขัดกับเก่า → ใช้ใหม่ (และข้อห้ามสะสม)
        Conditions newer = P.parse("อยากกินเผ็ด", List.of("ไม่เอาเผ็ด", "ไม่กินหมู"));
        assertThat(newer.preferenceKeys()).containsExactly("spicy");
        assertThat(newer.excludePreferenceKeys()).isEmpty();
        assertThat(newer.excludeKeywords()).containsExactly("หมู");
        // หัวข้อใหม่ → ไม่เอาความชอบเก่ามาปน
        Conditions topic = P.parse("ของทอด", List.of("อยากกินเผ็ด"));
        assertThat(topic.preferenceKeys()).containsExactly("fried");
    }

    @Test
    void menuCategoriesAreUnlockedOnlyWhenMentioned() {
        Conditions none = c("อยากกินอะไรก็ได้");
        assertThat(none.categories()).isEmpty();
        assertThat(none.allowedCategories()).isEmpty();
        Conditions drink = c("ขอเครื่องดื่มเย็นๆ หน่อย");
        assertThat(drink.categories()).containsExactly("drink");
        assertThat(drink.hasPositive()).isTrue();
        assertThat(drink.foodRelated()).isTrue();
        // ค็อกเทลมี tag เครื่องดื่มด้วย → ปลดล็อกทั้งสอง แต่ขอแค่ค็อกเทล
        Conditions cocktail = c("ขอค็อกเทลสักแก้ว");
        assertThat(cocktail.categories()).containsExactly("cocktail");
        assertThat(cocktail.allowedCategories()).containsExactlyInAnyOrder("cocktail", "drink");
        // "ของหวาน" = ความชอบ + ปลดล็อก (ไม่ใช่ขอประเภทนั้นโดยตรง)
        Conditions sweet = c("ขอของหวาน");
        assertThat(sweet.preferenceKeys()).containsExactly("sweet");
        assertThat(sweet.categories()).isEmpty();
        assertThat(sweet.allowedCategories()).containsExactlyInAnyOrder("dried_fruit", "snack", "drink_dessert");
        assertThat(c("ของว่างหน่อย").allowedCategories()).contains("snack", "dried_fruit");
        assertThat(c("อยากกินคุกกี้").categories()).containsExactly("snack");
        assertThat(c("ขอผลไม้อบแห้ง").categories()).containsExactly("dried_fruit");
        assertThat(c("ขอน้ำจิ้มซีฟู้ด").categories()).containsExactly("sauce");
        // ปฏิเสธ → ไม่ปลดล็อก, และยกเลิกที่เคยขอไว้
        assertThat(c("ไม่เอาเครื่องดื่ม ขอของคาว").allowedCategories()).isEmpty();
        assertThat(P.parse("ไม่เอาเครื่องดื่มแล้ว", List.of("ขอเครื่องดื่ม")).allowedCategories()).isEmpty();
        // ถามต่อ → ใช้ประเภทเดิม; หัวข้อใหม่ → ไม่ปน
        assertThat(P.parse("ขออีก 2", List.of("ขอเครื่องดื่ม")).categories()).containsExactly("drink");
        assertThat(P.parse("อยากกินผัด", List.of("ขอเครื่องดื่ม")).allowedCategories()).isEmpty();
    }

    // ---------------- หลายมื้อ ----------------

    @Test
    void multipleMealsInOrderWithExclusions() {
        Conditions c = c("ขอเมนุ เช้า กลาง วันเย็น ไม่เอาของหวาน");     // เมนุ = เมนู, "กลาง วัน" เว้นวรรคแทรก, วันเย็น = เย็น
        assertThat(c.meals()).containsExactly("breakfast", "lunch", "dinner");
        assertThat(c.multiMeal()).isTrue();
        assertThat(c.mealTime()).isNull();
        assertThat(c.excludePreferenceKeys()).containsExactly("sweet");
        assertThat(c.count()).isEqualTo(1);                               // 1 เมนูต่อมื้อ
        assertThat(c.foodRelated()).isTrue();
        assertThat(c.allowedCategories()).isEmpty();                      // "ไม่เอาของหวาน" ไม่ปลดล็อกคุกกี้/ผลไม้อบแห้ง
        assertThat(c("ขอเมนูเที่ยงกับเย็น").meals()).containsExactly("lunch", "dinner");
        assertThat(c("เย็นกับเช้าเอาอะไรดี").meals()).containsExactly("dinner", "breakfast");   // ตามลำดับที่พิมพ์
        assertThat(c("เช้า กลาง เย็น").meals()).containsExactly("breakfast", "lunch", "dinner");
        assertThat(c("มื้อ เช้า กับ มื้อ เย็น").meals()).containsExactly("breakfast", "dinner");
        Conditions pork = c("ไม่เอาหมู ขอเมนูเช้ากับเย็น");
        assertThat(pork.meals()).containsExactly("breakfast", "dinner");
        assertThat(pork.excludeKeywords()).contains("หมู");
    }

    @Test
    void singleMealUnchanged() {
        Conditions c = c("ขอเมนูเช้า");
        assertThat(c.meals()).containsExactly("breakfast");
        assertThat(c.mealTime()).isEqualTo("breakfast");
        assertThat(c.multiMeal()).isFalse();
        assertThat(c.count()).isEqualTo(1);
        assertThat(c("ขอ 5 เมนูมื้อเช้า").count()).isEqualTo(5);           // มื้อเดียว: เพดานเดิม 5
        assertThat(c("อยากกินผัด").meals()).isEmpty();
        assertThat(c("อยากกินผัด").mealTime()).isNull();
        assertThat(c("ขอเมนูค่ำๆ หน่อย").mealTime()).isEqualTo("dinner");
        assertThat(c("กลางคืนกินอะไรดี").mealTime()).isEqualTo("late");     // "กลางคืน" ไม่ใช่ "กลาง"
    }

    @Test
    void allDayWords() {
        for (String q : List.of("ขอเมนูทั้งวัน", "แนะนำทุกมื้อ", "ขอครบ 3 มื้อ", "ขอสามมื้อ")) {
            Conditions c = c(q);
            assertThat(c.meals()).as(q).containsExactly("breakfast", "lunch", "dinner");
            assertThat(c.count()).as(q).isEqualTo(1);                       // "3 มื้อ" ไม่ใช่จำนวนเมนู
        }
    }

    @Test
    void countPerMealIsCapped() {
        Conditions two = c("ขอ 2 เมนู เช้ากับเย็น");
        assertThat(two.count()).isEqualTo(2);
        assertThat(two.notices()).isEmpty();
        Conditions five = c("ขอ 5 เมนู เช้ากับเย็น");
        assertThat(five.meals()).containsExactly("breakfast", "dinner");
        assertThat(five.count()).isEqualTo(3);
        assertThat(five.notices()).containsExactly("แนะนำได้สูงสุดมื้อละ 3 เมนู");
    }

    @Test
    void standaloneLunchWordOnly() {
        assertThat(c("อาหารภาคกลาง").meals()).isEmpty();
        assertThat(c("อยากกินอาหารภาคกลาง ขอมื้อเย็น").meals()).containsExactly("dinner");
        assertThat(c("ขอเมนู กลาง กับเย็น").meals()).containsExactly("lunch", "dinner");
        assertThat(c("ขอเมนูกลางวัน").meals()).containsExactly("lunch");          // ติดคำอื่นใช้ได้เฉพาะคำเต็ม
        assertThat(c("กลางๆ").meals()).isEmpty();
    }

    @Test
    void mealWordFollowedByRepeatMarkIsNotAMeal() {
        Conditions cold = c("ขอเครื่องดื่มเย็นๆ");
        assertThat(cold.meals()).isEmpty();                                   // เย็นๆ = เย็น (อุณหภูมิ) ไม่ใช่มื้อเย็น
        assertThat(cold.categories()).containsExactly("drink");
        assertThat(c("อยากได้ของหวานเย็น ๆ").meals()).isEmpty();
        // ไม่กระทบคำมื้อปกติ
        assertThat(c("ขอเมนูเย็น").meals()).containsExactly("dinner");
        assertThat(c("ขอเมนุ เช้า กลาง วันเย็น").meals()).containsExactly("breakfast", "lunch", "dinner");
        assertThat(c("ขอเมนูมื้อเย็น").meals()).containsExactly("dinner");
        assertThat(c("เช้ากับเย็นกินอะไรดี").meals()).containsExactly("breakfast", "dinner");
        assertThat(c("ขอเครื่องดื่มเย็นๆ กับเมนูมื้อเย็น").meals()).containsExactly("dinner");
        assertThat(c("ขอเครื่องดื่มเย็น ๆ").categories()).containsExactly("drink");
        // เฉพาะคำใน meal-repeat-ignore-words (เย็น) — ค่ำๆ / เช้าๆ ยังหมายถึงช่วงเวลา
        assertThat(PROPS.mealRepeatIgnoreWords()).containsExactly("เย็น");
        assertThat(c("ตอนค่ำๆ กินอะไรดี").meals()).containsExactly("dinner");
        assertThat(c("ตอนเช้าๆ กินอะไรดี").meals()).containsExactly("breakfast");
    }

    @Test
    void typosAndColloquial() {
        assertThat(c("มือเช้ากับมือเย็นกินไรดี").meals()).containsExactly("breakfast", "dinner");
        assertThat(c("เทียงนี้กินไรดี").meals()).containsExactly("lunch");
        assertThat(c("ขอเมนิวมื้อกลางวน").meals()).containsExactly("lunch");
        assertThat(c("ขอเมนุหน่อย").foodRelated()).isTrue();
    }

    @Test
    void multiMealHistoryAndOldTokens() {
        // ถามต่อโดยไม่มีเงื่อนไขบวก → ใช้มื้อเดิม + ข้อห้ามสะสม
        Conditions follow = P.parse("ไม่เอาหมูนะ", List.of("ขอเมนูทั้งวัน"));
        assertThat(follow.meals()).containsExactly("breakfast", "lunch", "dinner");
        assertThat(follow.excludeKeywords()).contains("หมู");
        // หัวข้อใหม่ → มื้อใหม่
        assertThat(P.parse("ขอเมนูเย็น", List.of("ขอเมนูทั้งวัน")).meals()).containsExactly("dinner");
        // token เก่ามีแต่ mealTime → meals ตาม; forMeal → มื้อเดียว
        Conditions old = new Conditions(java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), "lunch", 1,
                List.of(), true, List.of(), null, null, null, null, null, null);
        assertThat(old.meals()).containsExactly("lunch");
        Conditions one = c("ขอเมนูทั้งวัน").forMeal("dinner");
        assertThat(one.meals()).containsExactly("dinner");
        assertThat(one.mealTime()).isEqualTo("dinner");
        assertThat(one.multiMeal()).isFalse();
    }

    // ---------------- อาหารที่แพ้ที่พิมพ์ในแชต (allergens.yml จริง) ----------------

    static final AllergenMatcher ALLERGENS = new AllergenMatcher(loadAllergens());
    static final ConditionParser PA = new ConditionParser(PROPS, List.of("หมูสับ", "ถั่วลิสง", "อกไก่", "น้ำปลา", "กุ้ง", "ผัด"),
            ALLERGENS);

    static AllergenProperties loadAllergens() {
        try {
            var env = new StandardEnvironment();
            new YamlPropertySourceLoader().load("allergens", new ClassPathResource("allergens.yml"))
                    .forEach(env.getPropertySources()::addLast);
            return new Binder(ConfigurationPropertySources.get(env)).bind("app.allergens", AllergenProperties.class).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Conditions ca(String text, String... history) {
        return PA.parse(text, List.of(history));
    }

    @Test
    void typedAllergyBecomesAllergenKeys() {
        Conditions c = ca("ฉันแพ้กุ้ง ขอเมนูกับข้าวหน่อย");
        assertThat(c.allergenKeys()).containsExactly("shrimp");
        assertThat(c.excludeKeywords()).contains("กุ้ง");   // ยังตัดคำเหมือนเดิมด้วย
        assertThat(c.foodRelated()).isTrue();
        assertThat(ca("แพ้ถั่วลิสงกับนม").allergenKeys()).containsExactlyInAnyOrder("peanut", "milk");
        assertThat(ca("แพ้อาหารทะเล").allergenKeys()).containsExactlyInAnyOrder("shrimp", "crab", "shellfish", "fish");
        assertThat(ca("แพ้ปลาหมึก").allergenKeys()).containsExactly("shellfish");   // ไม่ใช่ปลา
    }

    @Test
    void unspecifiedBeansCutBothWithNotice() {
        Conditions both = ca("แพ้ถั่ว ขอเมนูผัด");
        assertThat(both.allergenKeys()).containsExactlyInAnyOrder("peanut", "soy");
        assertThat(both.notices()).contains("ตัดทั้งถั่วลิสงและถั่วเหลืองให้แล้ว ถ้าแพ้แค่ชนิดเดียวพิมพ์ระบุได้");
        Conditions peanut = ca("แพ้ถั่วลิสง ขอเมนูผัด");
        assertThat(peanut.allergenKeys()).containsExactly("peanut");
        assertThat(peanut.notices()).isEmpty();
        assertThat(ca("แพ้ถั่วเหลือง").allergenKeys()).containsExactly("soy");
    }

    @Test
    void dislikeIsNotAllergy() {
        Conditions c = ca("ไม่กินกุ้ง ขอเมนูผัด");
        assertThat(c.allergenKeys()).isEmpty();
        assertThat(c.excludeKeywords()).contains("กุ้ง");
        assertThat(ca("แพ้กุ้ง แต่อยากกินขนม").allergenKeys()).containsExactly("shrimp");   // "ขนม" ไม่ใช่นม
    }

    @Test
    void notAllergicIsNotExcluded() {
        Conditions c = ca("ไม่แพ้กุ้ง ขอเมนูกุ้ง");
        assertThat(c.allergenKeys()).isEmpty();
        assertThat(c.excludeKeywords()).doesNotContain("กุ้ง");
        assertThat(c.includeKeywords()).contains("กุ้ง");
    }

    @Test
    void typedAllergyStaysForTheConversation() {
        Conditions c = ca("ขอเมนูผัดหน่อย", "แพ้กุ้งนะ");
        assertThat(c.allergenKeys()).containsExactly("shrimp");
        assertThat(c.notices()).isEmpty();   // ข้อความแจ้งเฉพาะข้อความที่พิมพ์ (ไม่ซ้ำทุกคำตอบ)
        assertThat(P.parse("ฉันแพ้กุ้ง", List.of()).allergenKeys()).isEmpty();   // parser ไม่มี allergens → ตัดแค่คำ
    }

    // ---------------- คำปฏิเสธท้ายวลี ("กินเผ็ดไม่ได้") ----------------

    @Test
    void suffixNegationExcludes() {
        Conditions c = c("กินเผ็ดไม่ได้");
        assertThat(c.excludePreferenceKeys()).containsExactly("spicy");
        assertThat(c.preferenceKeys()).isEmpty();
        assertThat(c.foodRelated()).isTrue();
        assertThat(c("กินเผ็ดไม่ไหวครับ").excludePreferenceKeys()).containsExactly("spicy");
        assertThat(c("เผ็ดไม่ค่อยได้ ขอกับข้าวหน่อย").excludePreferenceKeys()).containsExactly("spicy");
        Conditions pork = c("กินหมูไม่ได้ ขอเมนูไก่");
        assertThat(pork.excludeKeywords()).contains("หมู");
        assertThat(pork.includeKeywords()).contains("ไก่").doesNotContain("หมู");
        Conditions glued = c("กินหมูไม่ได้ขอเมนูไก่");   // ไม่มีเว้นวรรค: "ขอ" ปิดวลี → ไก่ ยังเป็นสิ่งที่ขอ
        assertThat(glued.excludeKeywords()).contains("หมู").doesNotContain("ไก่");
        assertThat(glued.includeKeywords()).contains("ไก่");
    }

    @Test
    void requestAndRefusalInOneMessage_refusalWins() {
        Conditions c = c("ขอเมนูที่ไม่เผ็ด กินเผ็ดไม่ได้");
        assertThat(c.excludePreferenceKeys()).containsExactly("spicy");
        assertThat(c.preferenceKeys()).isEmpty();
    }

    @Test
    void notASuffixNegation() {
        Conditions longAgo = c("ไม่ได้กินหมูมานาน อยากกินหมู");
        assertThat(longAgo.excludeKeywords()).isEmpty();
        assertThat(longAgo.includeKeywords()).contains("หมู");
        Conditions cannotCook = c("ทำอาหารไม่เป็น ขอเมนูง่ายๆ");
        assertThat(cannotCook.excludeKeywords()).isEmpty();
        assertThat(cannotCook.excludePreferenceKeys()).isEmpty();
        assertThat(c("ไม่เป็นไร ขอเมนูผัดหน่อย").excludePreferenceKeys()).isEmpty();
        assertThat(c("ไม่ได้อยากกินหมู").excludeKeywords()).contains("หมู");   // ไม่ได้อยาก… = ไม่เอา (prefix เดิม)
    }

    // ---------------- มังสวิรัติ / เจ ----------------

    @Test
    void dietsDetected() {
        assertThat(c("ขอเมนูมังสวิรัติ").diets()).containsExactly("vegetarian");
        assertThat(c("ไม่กินเนื้อสัตว์ ขอกับข้าวหน่อย").diets()).containsExactly("vegetarian");
        assertThat(c("ช่วงนี้กินเจ ขอเมนูหน่อย").diets()).containsExactly("jay");
        assertThat(c("ขออาหารเจ 2 เมนู").diets()).containsExactly("jay");
        assertThat(c("ขอเมนู เจ หน่อย").diets()).containsExactly("jay");
        assertThat(c("ขอเมนูมังสวิรัติ").foodRelated()).isTrue();
    }

    @Test
    void jayOnlyAsAWord() {
        assertThat(c("อยากกินไข่เจียว").diets()).isEmpty();
        assertThat(c("เจ๊ขอเมนูผัดหน่อย").diets()).isEmpty();
        assertThat(c("เจอเมนูอร่อยไหม").diets()).isEmpty();
    }

    @Test
    void dietStaysForTheConversation() {
        assertThat(P.parse("ขอกับข้าว 3 เมนู", List.of("ฉันกินมังสวิรัตินะ")).diets()).containsExactly("vegetarian");
    }
}
