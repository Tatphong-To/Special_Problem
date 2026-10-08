package com.food.backend.service.analysis;

import com.food.backend.service.analysis.AdviceChecker.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ตรวจคำแนะนำจาก LLM ว่าสรุปหมู่อาหารตรงกับผลจากโค้ด (คำจาก analysis-rules.yml จริง) */
class AdviceCheckerTest {

    private static final AdviceChecker CHECKER = new AdviceChecker(AnalysisRulesTest.RULES.props().adviceCheck());
    /** ผู้ใช้มี: เนื้อสัตว์ ข้าว-แป้ง ไขมัน — ขาด: เกลือแร่ (ผัก) วิตามิน (ผลไม้) */
    private static final List<String> PRESENT = List.of("protein", "carb", "fat");
    private static final List<String> MISSING = List.of("mineral", "vitamin");
    private static final List<String> ALL = List.of("protein", "carb", "mineral", "vitamin", "fat");

    private static AdviceChecker.Result check(String text) {
        return CHECKER.check(text, PRESENT, MISSING);
    }

    private static AdviceChecker.Result checkComplete(String text) {
        return CHECKER.check(text, ALL, List.of());
    }

    @Test
    void correctAdvicePasses() {
        assertThat(check("วันนี้คุณยังขาดผักและผลไม้ ลองเพิ่มผักใบเขียวในมื้อเย็น และกินผลไม้แทนขนมหวาน").verdict()).isEqualTo(Verdict.OK);
        assertThat(check("ยังขาดหมู่เกลือแร่ (ผัก) และวิตามิน (ผลไม้) ควรเพิ่มในมื้อถัดไป และลดของทอด").verdict()).isEqualTo(Verdict.OK);
        assertThat(check("วันนี้ยังกินไม่ครบ 5 หมู่ ยังขาดผักและผลไม้ ลองเพิ่มสลัดผักในมื้อถัดไป").verdict()).isEqualTo(Verdict.OK);
        assertThat(check("ควรเพิ่มผักและผลไม้ในมื้อถัดไป และลดเครื่องดื่มหวานเพื่อสุขภาพที่ดีในระยะยาว").verdict()).isEqualTo(Verdict.OK);
        assertThat(checkComplete("วันนี้คุณกินครบ 5 หมู่แล้ว รักษาพฤติกรรมนี้ต่อไป และดื่มน้ำเปล่าให้เพียงพอ").verdict()).isEqualTo(Verdict.OK);
    }

    @Test
    void ignoresLookalikesAndOtherClauses() {
        // "ขนม" มีคำว่า "นม" (หมู่ 1) — ไม่นับ
        assertThat(check("วันนี้ยังขาดผักและผลไม้ ลองลดขนมหวานและไม่มีขนมระหว่างมื้อ").verdict()).isEqualTo(Verdict.OK);
        // คำหมู่ใน clause ถัดไป (หลังวรรค) ไม่ถือว่า "ขาด"
        assertThat(check("ยังขาดผัก แต่กินเนื้อสัตว์เพียงพอแล้ว และควรเพิ่มผลไม้").verdict()).isEqualTo(Verdict.OK);
        // "ไม่ขาด" = มี
        assertThat(check("คุณไม่ขาดโปรตีนเลย แต่ยังขาดผักและผลไม้").verdict()).isEqualTo(Verdict.OK);
    }

    @Test
    void claimsCompleteWhileMissingIsRejected() {
        // ข้อความจริงที่ qwen3.5:9b เคยตอบ (2026-10-04)
        var r = check("วันนี้คุณทานหมู่อาหารครบถ้วนดีแล้ว แต่ยังขาดผักและผลไม้เพื่อให้ได้รับเกลือแร่และวิตามินที่ร่างกายต้องการ");
        assertThat(r.verdict()).isEqualTo(Verdict.REJECT);
        assertThat(r.reason()).isEqualTo("claims-complete-but-missing");
        assertThat(check("เยี่ยมมาก วันนี้คุณกินครบ 5 หมู่แล้ว ลองลดเครื่องดื่มหวานลงอีกนิด").verdict()).isEqualTo(Verdict.REJECT);
        assertThat(check("อาหารวันนี้ครบทุกหมู่ ดีมาก แต่ควรเพิ่มผักให้มากขึ้น").verdict()).isEqualTo(Verdict.REJECT);
    }

    @Test
    void claimsIncompleteWhileCompleteIsRejected() {
        var r = checkComplete("วันนี้ยังกินไม่ครบ 5 หมู่ ควรเพิ่มผักและผลไม้ในมื้อถัดไป");
        assertThat(r.verdict()).isEqualTo(Verdict.REJECT);
        assertThat(r.reason()).isEqualTo("claims-incomplete-but-complete");
    }

    @Test
    void claimsMissingAPresentGroupIsRetried() {
        var protein = check("วันนี้ขาดโปรตีนและผัก ควรเพิ่มไข่และผักใบเขียวในมื้อถัดไป");
        assertThat(protein.verdict()).isEqualTo(Verdict.RETRY);
        assertThat(protein.reason()).isEqualTo("claims-missing-present-group:protein");
        // คำที่คนใช้จริง: "ข้าว" = หมู่ข้าว-แป้ง ที่ผู้ใช้มี
        assertThat(check("คุณยังไม่ได้กินข้าวและผลไม้เลย ควรเพิ่มในมื้อถัดไป").reason()).isEqualTo("claims-missing-present-group:carb");
        assertThat(check("วันนี้ได้รับไขมันไม่เพียงพอ และยังขาดผักผลไม้").verdict()).isEqualTo(Verdict.OK);  // "ไม่เพียงพอ" มาหลังคำหมู่
        assertThat(check("ยังขาดไขมันดีและผัก ลองเพิ่มอะโวคาโดกับผลไม้").reason()).isEqualTo("claims-missing-present-group:fat");
    }

    @Test
    void notMentioningMissingGroupsIsRetried() {
        var r = check("ลดเครื่องดื่มหวานและกินอาหารเช้าให้ตรงเวลา จะช่วยให้สุขภาพดีขึ้นในระยะยาว");
        assertThat(r.verdict()).isEqualTo(Verdict.RETRY);
        assertThat(r.reason()).isEqualTo("missing-groups-not-mentioned");
    }

    @Test
    void foreignScriptIsRejected() {
        // ข้อความจริงจากการเปรียบเทียบโมเดล (2026-10-08): qwen3.5:9b ใส่ "继续保持" กลางคำแนะนำ
        var r = CHECKER.check("ยังขาดผักและผลไม้ ลองเพิ่มในมื้อถัดไป继续保持แบบนี้ไปเรื่อยๆ นะคะ", PRESENT, MISSING, List.of("ผัดกะเพรา"));
        assertThat(r.verdict()).isEqualTo(Verdict.REJECT);
        assertThat(r.reason()).isEqualTo("advice-foreign-script");
        // ญี่ปุ่น / เกาหลี ก็ไม่ผ่าน
        assertThat(CHECKER.check("ยังขาดผักและผลไม้ おいしい ลองเพิ่มนะ", PRESENT, MISSING, List.of()).reason()).isEqualTo("advice-foreign-script");
        assertThat(CHECKER.check("ยังขาดผักและผลไม้ 맛있어 ลองเพิ่มนะ", PRESENT, MISSING, List.of()).reason()).isEqualTo("advice-foreign-script");
    }

    @Test
    void thaiAdvicePassesForeignScriptCheck() {
        var r = CHECKER.check("วันนี้คุณยังขาดผักและผลไม้ ลองเพิ่มผักใบเขียวในมื้อเย็น และกินผลไม้แทนขนมหวาน", PRESENT, MISSING, List.of("ผัดกะเพรา"));
        assertThat(r.verdict()).isEqualTo(Verdict.OK);
    }

    @Test
    void cjkFromTheEatenMenuNamesIsAllowed() {
        // ชื่อเมนูจริงใน DB มีอักษรเกาหลี (จัมปง 짬뽕) — อ้างชื่อเมนูที่กินได้
        var r = CHECKER.check("จัมปง (짬뽕) อร่อยดี แต่วันนี้ยังขาดผักและผลไม้ ลองเพิ่มในมื้อถัดไปนะ", PRESENT, MISSING, List.of("จัมปง (짬뽕)"));
        assertThat(r.verdict()).isEqualTo(Verdict.OK);
        // ตัวอักษรที่ไม่ได้อยู่ในชื่อเมนูยังไม่ผ่าน
        assertThat(CHECKER.check("จัมปง (짬뽕) อร่อยมาก 맛있어 แต่ยังขาดผักและผลไม้", PRESENT, MISSING, List.of("จัมปง (짬뽕)")).reason())
                .isEqualTo("advice-foreign-script");
    }

    @Test
    void allAdviceTemplatesAreFreeOfCjk() {
        var t = AnalysisRulesTest.RULES.props().adviceTemplates();
        List<String> all = new java.util.ArrayList<>(t.missingGroup().values());
        all.addAll(t.lowCategory().values());
        all.add(t.allGood());
        assertThat(all).isNotEmpty().allSatisfy(x -> assertThat(AdviceChecker.CJK.matcher(x).find()).as(x).isFalse());
    }
}
