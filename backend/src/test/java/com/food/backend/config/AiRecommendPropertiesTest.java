package com.food.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** โหลด app.ai-recommend.unsupported: patterns ผิด → ล้มตอนโหลด config (fail fast) พร้อมบอกหัวข้อและ pattern */
class AiRecommendPropertiesTest {

    private static AiRecommendProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bind("app.ai-recommend", AiRecommendProperties.class).get();
    }

    @Test
    void invalidPatternFailsWhenConfigIsLoaded() {
        assertThatThrownBy(() -> bind(Map.of(
                "app.ai-recommend.unsupported.budget.label", "งบประมาณ",
                "app.ai-recommend.unsupported.budget.patterns[0]", "งบ(?=ไม่",
                "app.ai-recommend.unsupported.budget.reply", "ตอนนี้ยังแนะนำตามงบประมาณไม่ได้")))
                .isInstanceOf(BindException.class)
                // ข้อความที่ Spring แสดงตอนแอปล้ม (ใน cause chain) บอกหัวข้อและ pattern ที่ผิด
                .hasStackTraceContaining("app.ai-recommend.unsupported.budget.patterns: invalid regex 'งบ(?=ไม่'");
    }

    @Test
    void patternsAreOptionalAndMatchTogetherWithWords() {
        var p = bind(Map.of(
                "app.ai-recommend.unsupported.plan.label", "แพลน",
                "app.ai-recommend.unsupported.plan.words[0]", "แพลน",
                "app.ai-recommend.unsupported.plan.reply", "ทำไม่ได้",
                "app.ai-recommend.unsupported.calories.label", "แคลอรี่",
                "app.ai-recommend.unsupported.calories.patterns[0]", "แคล(?!เซียม)",
                "app.ai-recommend.unsupported.calories.reply", "ไม่มีข้อมูล"));
        assertThat(p.unsupported().get("plan").patterns()).isEmpty();
        assertThat(p.unsupported().get("plan").matches("จัดแพลนให้หน่อย")).isTrue();
        assertThat(p.unsupported().get("calories").words()).isEmpty();
        assertThat(p.unsupported().get("calories").matches("แคลต่ำ")).isTrue();
        assertThat(p.unsupported().get("calories").matches("แคลเซียมสูง")).isFalse();
        assertThat(new AiRecommendProperties.Unsupported("x", null, null, "y").matches("อะไรก็ได้")).isFalse();
        assertThat(List.of(p.unsupported().keySet().toArray())).contains("plan", "calories");
    }
}
