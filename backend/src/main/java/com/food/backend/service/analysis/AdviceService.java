package com.food.backend.service.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AnalysisProperties;
import com.food.backend.config.AnalysisProperties.FoodGroup;
import com.food.backend.config.LlmProperties;
import com.food.backend.service.analysis.AnalysisRules.Scores;
import com.food.backend.service.analysis.llm.LlmClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * คำแนะนำในผลวิเคราะห์: LLM เขียนจากผลที่โค้ดคำนวณแล้ว (ไม่ได้คำนวณเอง) — ส่งเฉพาะ อายุ เพศ BMI หมู่ที่มี/ขาด คะแนน 4 ด้าน
 * ชื่อเมนูที่กิน คำตอบแบบสอบถาม (ไม่มีชื่อผู้ใช้/อีเมล). บังคับ JSON {advice} ไทย 2–4 ประโยค และตรวจก่อนใช้.
 * คำตอบว่าง / JSON ผิด / error → ลองใหม่ทันที 1 ครั้ง ภายในเวลารวม app.llm.timeout → ไม่ได้ = template (งานไม่ FAILED)
 * มีอักษรจีน/ญี่ปุ่น/เกาหลีที่ไม่ได้อยู่ในชื่อเมนูที่ส่งไป → template ทันที (AdviceChecker, reason=advice-foreign-script)
 */
@Service
public class AdviceService {

    private static final Logger log = LoggerFactory.getLogger(AdviceService.class);

    static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"advice\":{\"type\":\"string\"}},\"required\":[\"advice\"]}";
    static final String SYSTEM = "คุณเป็นผู้ช่วยด้านโภชนาการของแอปแนะนำเมนูอาหาร เขียนคำแนะนำภาษาไทย 2-4 ประโยค "
            + "จากผลวิเคราะห์ที่ระบบคำนวณให้แล้วเท่านั้น ห้ามคำนวณหรือแต่งตัวเลขใหม่ ห้ามตั้งชื่อเมนูอาหารใหม่ "
            + "ห้ามวินิจฉัยโรคหรือแนะนำยา ใช้น้ำเสียงเป็นกันเองและให้กำลังใจ "
            + "เรื่องหมู่อาหารต้องสรุปตามรายการ \"หมู่อาหารที่มี\" และ \"หมู่อาหารที่ยังขาด\" ที่ให้ไปเท่านั้น: "
            + "ห้ามบอกว่าขาดหมู่ที่อยู่ในรายการที่มี ถ้ามีหมู่ที่ขาดห้ามบอกว่ากินครบ 5 หมู่ และต้องพูดถึงหมู่ที่ขาด "
            + "ตอบเป็น JSON {\"advice\": \"...\"} เท่านั้น";
    private static final Pattern THAI = Pattern.compile("[\\u0E00-\\u0E7F]");
    private static final int MIN_CHARS = 30;
    private static final int MAX_CHARS = 700;
    private static final Duration MIN_ATTEMPT = Duration.ofSeconds(2);

    /** ผลที่ได้ — source = llm | template; model = ชื่อโมเดล (template = null) */
    public record Advice(String text, String source, String model) {
    }

    /**
     * ข้อมูลที่ส่งให้ LLM (ไม่มีข้อมูลระบุตัวตน). presentGroups / missingGroups = ชื่อที่แสดงใน prompt;
     * presentKeys / missingKeys = key หมู่ (ใช้ตรวจคำตอบ + เลือก template)
     */
    public record Context(int age, String genderLabel, String bmi, String bmiCategory, List<String> presentGroups,
                          List<String> missingGroups, Scores scores, int totalScore, String levelLabel,
                          List<String> menuNames, Map<String, String> answers,
                          List<String> presentKeys, List<String> missingKeys) {
    }

    /** จำนวนคำแนะนำจาก LLM ที่ถูกตีกลับตั้งแต่ backend เริ่ม (log เท่านั้น) */
    private static final AtomicLong REJECTED = new AtomicLong();

    private final LlmClient llm;
    private final LlmProperties llmProps;
    private final AnalysisRules rules;
    private final ObjectMapper json;
    private final AdviceChecker checker;

    public AdviceService(LlmClient llm, LlmProperties llmProps, AnalysisRules rules, ObjectMapper json) {
        this.llm = llm;
        this.llmProps = llmProps;
        this.rules = rules;
        this.json = json;
        this.checker = new AdviceChecker(rules.props().adviceCheck());
    }

    public Advice write(Context ctx) {
        if (llmProps.enabled()) {
            String prompt = prompt(ctx);
            long deadline = System.nanoTime() + llmProps.timeout().toNanos();
            for (int attempt = 1; attempt <= 2; attempt++) {
                Duration left = Duration.ofNanos(deadline - System.nanoTime());
                if (left.compareTo(MIN_ATTEMPT) < 0) break;
                try {
                    String advice = validate(llm.completeJson(SYSTEM, prompt, SCHEMA, left));
                    if (advice == null) {
                        rejected("invalid-json-length-or-language", attempt);
                        continue;
                    }
                    AdviceChecker.Result r = checker.check(advice, ctx.presentKeys(), ctx.missingKeys(), ctx.menuNames());
                    if (r.verdict() == AdviceChecker.Verdict.OK) return new Advice(advice, "llm", llm.model());
                    rejected(r.reason(), attempt);
                    if (r.verdict() == AdviceChecker.Verdict.REJECT) break;   // ขัดกับผลจากโค้ดชัดเจน → template ทันที
                } catch (LlmClient.LlmException e) {
                    log.warn("LLM advice failed, attempt {}: {}", attempt, e.getMessage());
                }
            }
        }
        return new Advice(template(ctx.missingKeys(), ctx.scores()), "template", null);
    }

    /** log เหตุผล (ไม่มีข้อความคำแนะนำ/ข้อมูลส่วนตัว) + จำนวนที่ถูกตีกลับทั้งหมด */
    private void rejected(String reason, int attempt) {
        log.warn("LLM advice rejected: reason={} attempt={} totalRejected={}", reason, attempt, REJECTED.incrementAndGet());
    }

    static long rejectedCount() {
        return REJECTED.get();
    }

    /** JSON {advice} ที่เป็นภาษาไทย ยาวพอเหมาะ → ข้อความ (trim); อย่างอื่น → null */
    String validate(String content) {
        try {
            JsonNode node = json.readTree(content);
            JsonNode a = node == null ? null : node.get("advice");
            if (a == null || !a.isTextual()) return null;
            String text = a.asText().strip().replaceAll("\\s+", " ");
            if (text.length() < MIN_CHARS || text.length() > MAX_CHARS || !THAI.matcher(text).find()) return null;
            return text;
        } catch (Exception e) {
            return null;
        }
    }

    String prompt(Context c) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("อายุ", c.age() + " ปี");
        data.put("เพศ", c.genderLabel());
        data.put("BMI", c.bmi() + " (" + c.bmiCategory() + ")");
        data.put("หมู่อาหารที่มี", c.presentGroups().isEmpty() ? "ไม่มี" : String.join(", ", c.presentGroups()));
        data.put("หมู่อาหารที่ยังขาด", c.missingGroups().isEmpty() ? "ไม่มี (ครบ 5 หมู่)" : String.join(", ", c.missingGroups()));
        int max = rules.props().scoring().maxPerCategory();
        data.put("คะแนนการกินอาหารที่มีประโยชน์", c.scores().beneficial() + "/" + max);
        data.put("คะแนนการกินอาหารที่ควรจำกัด (สูง = กินน้อย ดี)", c.scores().limit() + "/" + max);
        data.put("คะแนนหวาน มัน เค็ม (สูง = ดี)", c.scores().sweetFatSalt() + "/" + max);
        data.put("คะแนนรูปแบบการกิน", c.scores().pattern() + "/" + max);
        data.put("คะแนนรวม", c.totalScore() + "/100 (" + c.levelLabel() + ")");
        data.put("เมนูที่กินวันนี้", String.join(", ", c.menuNames()));
        data.put("คำตอบแบบสอบถาม", c.answers());
        try {
            return "ผลวิเคราะห์พฤติกรรมการกินวันนี้:\n" + json.writerWithDefaultPrettyPrinter().writeValueAsString(data)
                    + "\nเขียนคำแนะนำ 2-4 ประโยค เน้นหมู่ที่ขาดและด้านที่คะแนนต่ำ"
                    + (c.missingGroups().isEmpty() ? " (วันนี้กินครบ 5 หมู่แล้ว)"
                    : " (ต้องพูดถึงหมู่ที่ขาด: " + String.join(", ", c.missingGroups()) + " และห้ามบอกว่ากินครบ 5 หมู่)");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** หมู่ที่ขาด (ไม่เกิน 2 ตามลำดับ config) + ด้านที่ต่ำกว่า low-score (ไม่เกิน 2 ต่ำสุดก่อน); ไม่มีเลย → all-good */
    public String template(List<String> missingKeys, Scores s) {
        AnalysisProperties.AdviceTemplates t = rules.props().adviceTemplates();
        List<String> sentences = new ArrayList<>();
        missingKeys.stream().limit(2).map(k -> t.missingGroup().get(k)).filter(x -> x != null && !x.isBlank())
                .forEach(sentences::add);
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        byCategory.put(AnalysisProperties.BENEFICIAL, s.beneficial());
        byCategory.put(AnalysisProperties.LIMIT, s.limit());
        byCategory.put(AnalysisProperties.SWEET_FAT_SALT, s.sweetFatSalt());
        byCategory.put(AnalysisProperties.PATTERN, s.pattern());
        byCategory.entrySet().stream()
                .filter(e -> e.getValue() < t.lowScore())
                .sorted(Map.Entry.comparingByValue(Comparator.naturalOrder()))
                .limit(2)
                .map(e -> t.lowCategory().get(e.getKey()))
                .filter(x -> x != null && !x.isBlank() && !sentences.contains(x))
                .forEach(sentences::add);
        if (sentences.isEmpty()) sentences.add(t.allGood());
        return String.join(" ", sentences);
    }

    /** "เกลือแร่ (ผัก)" */
    public static String groupWithExample(FoodGroup g) {
        return g.label() + " (" + g.example() + ")";
    }
}
