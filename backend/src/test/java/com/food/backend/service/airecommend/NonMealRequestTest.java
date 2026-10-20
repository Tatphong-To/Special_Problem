package com.food.backend.service.airecommend;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ข้อความแชตที่ขอเมนูที่ไม่ใช่มื้ออาหาร (non-meal-request ใน ai-recommend-rules.yml จริง) */
class NonMealRequestTest {

    private static final ConditionParser PARSER = new ConditionParser(ConditionParserTest.PROPS, List.of("กะเพรา", "หมู", "ขนมจีน"));

    private static boolean asks(String message) {
        return AiChatService.nonMealRequest(ConditionParserTest.PROPS.nonMealRequest(), List.of("sweet"),
                PARSER.parse(message, List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ขอของหวาน", "อยากกินของหวานหลังข้าว", "ขอเครื่องดื่มเย็นๆ", "แนะนำค็อกเทลหน่อย", "อยากกินเค้ก",
            "ขอขนมหวาน 3 อย่าง", "อยากกินหวานๆ", "ขอน้ำผลไม้", "อยากได้ไอติม", "ขนมขบเคี้ยวอะไรดี"})
    void refused(String message) {
        assertThat(asks(message)).as(message).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ขอกะเพราหมู", "ไม่เอาของหวาน", "ไม่เอาเครื่องดื่ม ขอกับข้าว", "ผัดหมูหวานๆ", "ขอของว่าง",
            "อยากกินขนมจีน", "มื้อเย็นกินอะไรดี", "ไม่เอาไอติม"})
    void normal(String message) {
        assertThat(asks(message)).as(message).isFalse();
    }

    @org.junit.jupiter.api.Test
    void replyFromConfig() {
        assertThat(ConditionParserTest.PROPS.nonMealRequest().reply())
                .isEqualTo("ระบบแนะนำเฉพาะเมนูอาหาร ลองบอกว่าอยากกินอาหารแบบไหนดูนะ");
    }
}
