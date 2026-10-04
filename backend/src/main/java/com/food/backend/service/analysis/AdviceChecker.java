package com.food.backend.service.analysis;

import com.food.backend.config.AnalysisProperties.AdviceCheck;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * ตรวจว่าคำแนะนำ (ข้อความไทย) สรุปเรื่องหมู่อาหารตรงกับผลที่โค้ดคำนวณ — ใช้คำจาก analysis-rules.yml (advice-check).
 * <ul>
 *   <li>REJECT: อ้างว่าครบ 5 หมู่ทั้งที่มีหมู่ที่ขาด / อ้างว่าไม่ครบทั้งที่ครบ → ใช้ template ทันที</li>
 *   <li>RETRY: บอกว่าขาดหมู่ที่ผู้ใช้มี / ไม่พูดถึงหมู่ที่ขาดเลย → ลองใหม่ได้</li>
 * </ul>
 * deterministic, ไม่มี state (เทสต์ได้โดยไม่ต้องมี LLM)
 */
public class AdviceChecker {

    public enum Verdict { OK, RETRY, REJECT }

    public record Result(Verdict verdict, String reason) {
        static final Result OK = new Result(Verdict.OK, null);
    }

    private static final Pattern CLAUSE_END = Pattern.compile("[\\s,.;:!?…()\\[\\]\"'“”]");

    private final AdviceCheck cfg;

    public AdviceChecker(AdviceCheck cfg) {
        this.cfg = cfg;
    }

    public Result check(String advice, Collection<String> present, Collection<String> missing) {
        String cleaned = advice;
        for (String w : cfg.ignoreWords()) cleaned = cleaned.replace(w, " ");
        final String text = cleaned;

        // อ้างว่าไม่ครบ / ครบ (ตัดวลี "ไม่ครบ ..." ออกก่อนหา "ครบ ..." เพราะมีคำซ้อนกัน)
        boolean saysIncomplete = cfg.incompletePhrases().stream().anyMatch(text::contains);
        String withoutIncomplete = text;
        for (String p : cfg.incompletePhrases()) withoutIncomplete = withoutIncomplete.replace(p, " ");
        boolean saysComplete = containsAny(withoutIncomplete, cfg.completePhrases());
        if (saysComplete && !missing.isEmpty()) return new Result(Verdict.REJECT, "claims-complete-but-missing");
        if (saysIncomplete && missing.isEmpty()) return new Result(Verdict.REJECT, "claims-incomplete-but-complete");

        // บอกว่าขาดหมู่ที่มีจริง
        Set<String> claimedMissing = claimedMissing(text);
        for (String g : claimedMissing) {
            if (present.contains(g)) return new Result(Verdict.RETRY, "claims-missing-present-group:" + g);
        }

        // ไม่พูดถึงหมู่ที่ขาดเลย
        if (!missing.isEmpty() && missing.stream().noneMatch(g -> containsAny(text, words(g)))) {
            return new Result(Verdict.RETRY, "missing-groups-not-mentioned");
        }
        return Result.OK;
    }

    /** หมู่ที่ข้อความบอกว่าขาด: คำหมู่อาหารที่อยู่ถัดจากคำว่า "ขาด" (ภายใน clause เดียวกัน ไม่เกิน lack-window ตัวอักษร) */
    Set<String> claimedMissing(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String lack : cfg.lackWords()) {
            int from = 0;
            int at;
            while ((at = text.indexOf(lack, from)) >= 0) {
                String window = clauseAfter(text, at + lack.length());
                for (Map.Entry<String, List<String>> e : cfg.groupWords().entrySet()) {
                    if (containsAny(window, e.getValue())) out.add(e.getKey());
                }
                from = at + lack.length();
            }
        }
        return out;
    }

    private String clauseAfter(String text, int start) {
        int i = start;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
        int end = Math.min(text.length(), i + cfg.lackWindow());
        var m = CLAUSE_END.matcher(text).region(i, end);
        return text.substring(i, m.find() ? m.start() : end);
    }

    private List<String> words(String group) {
        return cfg.groupWords().getOrDefault(group, List.of());
    }

    private static boolean containsAny(String text, Collection<String> words) {
        return words.stream().anyMatch(text::contains);
    }
}
