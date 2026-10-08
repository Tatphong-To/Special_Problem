package com.food.backend.service.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.LlmProperties;
import com.food.backend.service.analysis.AnalysisRules.Scores;
import com.food.backend.service.analysis.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** LLM เขียนคำแนะนำ: คำตอบผิด/ว่าง/ล่ม → ลองใหม่ 1 ครั้ง → template (งานไม่ล้ม) */
class AdviceServiceTest {

    private static final String GOOD = "{\"advice\":\"วันนี้ควรเพิ่มผักและผลไม้ในมื้อถัดไป และลดเครื่องดื่มหวานลงเพื่อสุขภาพที่ดีขึ้นในระยะยาว\"}";

    private final LlmClient llm = mock(LlmClient.class);

    private AdviceService service(String provider, Duration timeout) {
        when(llm.model()).thenReturn("qwen3.5:9b");
        return new AdviceService(llm, new LlmProperties(provider, "http://x", "qwen3.5:9b", timeout, "30m", false, 0.3, 400),
                AnalysisRulesTest.RULES, new ObjectMapper());
    }

    private static AdviceService.Context ctx() {
        return new AdviceService.Context(25, "หญิง", "21.5", "ปกติ", List.of("เนื้อสัตว์", "ข้าว-แป้ง"),
                List.of("เกลือแร่ (ผัก)", "วิตามิน (ผลไม้)"), new Scores(8, 10, 20, 22), 60, "ดี",
                List.of("ผัดกะเพรา"), Map.of("วันนี้กินอาหารเช้าไหม", "กิน"),
                List.of("protein", "carb"), List.of("mineral", "vitamin", "fat"));
    }

    @Test
    void validJsonIsUsed() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn(GOOD);
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("llm");
        assertThat(a.model()).isEqualTo("qwen3.5:9b");
        assertThat(a.text()).startsWith("วันนี้ควรเพิ่มผัก");
        verify(llm, times(1)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void invalidThenValidRetriesOnce() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn("{\"advice\": 5}", GOOD);
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("llm");
        verify(llm, times(2)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void badJsonTwiceFallsBackToTemplate() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn("not json", "{\"advice\":\"short\"}");
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("template");
        assertThat(a.model()).isNull();
        assertThat(a.text()).contains("ยังขาดผัก").contains("ยังขาดผลไม้");   // ประโยคตามหมู่ที่ขาด (key)
        verify(llm, times(2)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void emptyOrDownOrTimeoutFallsBackToTemplate() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenThrow(new LlmClient.LlmException("empty content"))
                .thenThrow(new LlmClient.LlmException("HttpTimeoutException"));
        assertThat(service("ollama", Duration.ofSeconds(45)).write(ctx()).source()).isEqualTo("template");
    }

    @Test
    void nonThaiAnswerIsRejected() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenReturn("{\"advice\":\"Eat more vegetables and fruits today, and drink less sugary drinks.\"}");
        assertThat(service("ollama", Duration.ofSeconds(45)).write(ctx()).source()).isEqualTo("template");
    }

    @Test
    void timeBudgetCoversTheRetry() {
        // งบเวลาน้อยกว่า 2 วิ → ไม่เรียก LLM เลย ใช้ template ทันที
        assertThat(service("ollama", Duration.ofMillis(500)).write(ctx()).source()).isEqualTo("template");
        verify(llm, never()).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void providerNoneNeverCallsLlm() {
        assertThat(service("none", Duration.ofSeconds(45)).write(ctx()).source()).isEqualTo("template");
        verify(llm, never()).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void promptHasNoIdentityAndTemplatePicksLowCategories() {
        var s = service("ollama", Duration.ofSeconds(45));
        String prompt = s.prompt(ctx());
        assertThat(prompt).contains("21.5").contains("เกลือแร่ (ผัก)").contains("ผัดกะเพรา").doesNotContain("@");
        String t = s.template(List.of(), new Scores(25, 5, 25, 10));
        assertThat(t).contains("ของทอด").contains("อาหารเช้า");   // ด้านที่ต่ำกว่า 15 (ต่ำสุดก่อน)
        assertThat(s.template(List.of(), new Scores(25, 25, 25, 25))).contains("สมดุล");
    }

    // ---------------- ตรวจเนื้อหาเรื่องหมู่อาหาร ----------------

    private static String json(String advice) {
        return "{\"advice\":\"" + advice + "\"}";
    }

    @Test
    void claimingCompleteWhileMissingUsesTemplateWithoutRetry() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenReturn(json("วันนี้คุณทานหมู่อาหารครบถ้วนดีแล้ว แต่ยังขาดผักและผลไม้เพื่อให้ได้รับเกลือแร่และวิตามิน"));
        long before = AdviceService.rejectedCount();
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("template");
        assertThat(AdviceService.rejectedCount() - before).isEqualTo(1);
        verify(llm, times(1)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void claimingMissingAPresentGroupIsRetriedOnce() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenReturn(json("วันนี้ขาดโปรตีนและผัก ควรเพิ่มไข่และผักใบเขียวในมื้อถัดไปเพื่อสุขภาพที่ดี"), GOOD);
        long before = AdviceService.rejectedCount();
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("llm");
        assertThat(AdviceService.rejectedCount() - before).isEqualTo(1);
        verify(llm, times(2)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void notMentioningMissingGroupsTwiceUsesTemplate() {
        String vague = json("ลดเครื่องดื่มหวานและกินอาหารเช้าให้ตรงเวลา จะช่วยให้สุขภาพดีขึ้นในระยะยาวแน่นอน");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn(vague, vague);
        long before = AdviceService.rejectedCount();
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("template");
        assertThat(AdviceService.rejectedCount() - before).isEqualTo(2);
        verify(llm, times(2)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void correctAdviceIsNotRejected() {
        long before = AdviceService.rejectedCount();
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenReturn(GOOD);
        assertThat(service("ollama", Duration.ofSeconds(45)).write(ctx()).source()).isEqualTo("llm");
        assertThat(AdviceService.rejectedCount() - before).isZero();
    }

    @Test
    void promptListsPresentAndMissingGroupsExplicitly() {
        String prompt = service("ollama", Duration.ofSeconds(45)).prompt(ctx());
        assertThat(prompt).contains("หมู่อาหารที่มี").contains("หมู่อาหารที่ยังขาด")
                .contains("ต้องพูดถึงหมู่ที่ขาด").contains("ห้ามบอกว่ากินครบ 5 หมู่");
        assertThat(AdviceService.SYSTEM).contains("ห้ามบอกว่าขาดหมู่ที่อยู่ในรายการที่มี");
    }

    @Test
    void foreignScriptUsesTemplateWithoutRetryAndLogsReason() {
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenReturn(json("วันนี้ยังขาดผักและผลไม้ ลองเพิ่มผักใบเขียวในมื้อถัดไป继续保持แบบนี้ไปเรื่อยๆ นะคะ"));
        long before = AdviceService.rejectedCount();
        var a = service("ollama", Duration.ofSeconds(45)).write(ctx());
        assertThat(a.source()).isEqualTo("template");
        assertThat(AdviceChecker.CJK.matcher(a.text()).find()).isFalse();
        assertThat(AdviceService.rejectedCount() - before).isEqualTo(1);
        verify(llm, times(1)).completeJson(anyString(), anyString(), anyString(), any());
    }

    @Test
    void cjkFromEatenMenuNameIsUsed() {
        var c = ctx();
        var withKorean = new AdviceService.Context(c.age(), c.genderLabel(), c.bmi(), c.bmiCategory(), c.presentGroups(), c.missingGroups(),
                c.scores(), c.totalScore(), c.levelLabel(), List.of("จัมปง (짬뽕)"), c.answers(), c.presentKeys(), c.missingKeys());
        when(llm.completeJson(anyString(), anyString(), anyString(), any()))
                .thenReturn(json("จัมปง (짬뽕) ให้เนื้อสัตว์และข้าว-แป้งแล้ว แต่ยังขาดผักและผลไม้ ลองเพิ่มในมื้อถัดไปนะ"));
        assertThat(service("ollama", Duration.ofSeconds(45)).write(withKorean).source()).isEqualTo("llm");
    }
}
