package com.food.backend.service.airecommend;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** ข้อความภาษาอังกฤษ (อักษรละตินเป็นส่วนใหญ่) → แนะนำกว้าง ๆ 1 เมนู + แจ้งว่ารองรับภาษาไทยเป็นหลัก */
class MostlyLatinTest {

    @Test
    void englishMessages() {
        assertThat(AiChatService.mostlyLatin("Can you recommend a spicy Thai dish for dinner?")).isTrue();
        assertThat(AiChatService.mostlyLatin("hungry")).isTrue();
    }

    @Test
    void thaiOrMixedMessages() {
        assertThat(AiChatService.mostlyLatin("ขอเมนูผัดหน่อย")).isFalse();
        assertThat(AiChatService.mostlyLatin("ขอเมนูแบบ KFC หน่อย")).isFalse();
        assertThat(AiChatService.mostlyLatin("ok")).isFalse();
        assertThat(AiChatService.mostlyLatin("123 456")).isFalse();
        assertThat(AiChatService.mostlyLatin(null)).isFalse();
    }
}
