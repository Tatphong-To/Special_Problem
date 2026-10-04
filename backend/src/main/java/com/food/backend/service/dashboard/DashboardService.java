package com.food.backend.service.dashboard;

import com.food.backend.api.dashboard.dto.DashboardDtos.*;
import com.food.backend.config.AnalysisProperties;
import com.food.backend.config.AnalysisProperties.FoodGroup;
import com.food.backend.config.AnalysisProperties.Level;
import com.food.backend.domain.analysis.AnalysisStatus;
import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.domain.analysis.EatingAnalysisMeal;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.repository.EatingAnalysisRepository;
import com.food.backend.service.analysis.AnalysisRules;
import com.food.backend.service.history.DailyAnalyses;
import com.food.backend.service.history.DailyAnalyses.Day;
import com.food.backend.service.history.HistoryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * หน้า Dashboard (/profile/dashboard): สรุปจากผลวิเคราะห์ล่าสุดของแต่ละวัน (logic เดียวกับหน้าประวัติ — {@link DailyAnalyses})
 * range: 1d = วันนี้ (เวลาไทย), 7d = 7 วันล่าสุดรวมวันนี้ (เฉลี่ยเฉพาะวันที่มีผล).
 * "ปริมาณสารอาหาร" ตอนนี้ = สัดส่วนหมู่อาหาร (มื้อที่มีหมู่ ÷ มื้อทั้งหมด) เพราะยังไม่มีปริมาณสารอาหารจริงต่อเมนู
 */
@Service
public class DashboardService {

    public static final String BASIS_GROUP_SHARE = "food-group-share";
    private static final int MAX_SCORE = 100;

    public enum Range {
        DAY("1d", "วันนี้", 1), WEEK("7d", "7 วันที่ผ่านมา", 7);

        final String code;
        final String label;
        final int days;

        Range(String code, String label, int days) {
            this.code = code;
            this.label = label;
            this.days = days;
        }

        public static Range parse(String code) {
            if (code == null || code.isBlank()) return DAY;
            for (Range r : values()) if (r.code.equals(code.strip())) return r;
            throw new FieldValidationException("range", "ช่วงเวลาต้องเป็น 1d หรือ 7d");
        }
    }

    private final DailyAnalyses daily;
    private final EatingAnalysisRepository analyses;
    private final AnalysisRules rules;
    private final Clock clock;

    public DashboardService(DailyAnalyses daily, EatingAnalysisRepository analyses, AnalysisRules rules, Clock clock) {
        this.daily = daily;
        this.analyses = analyses;
        this.rules = rules;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(UUID userId, Range range) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), AnalysisRules.ZONE);
        LocalDate from = today.minusDays(range.days - 1L);
        boolean hasAny = analyses.existsByUserIdAndStatus(userId, AnalysisStatus.DONE);
        List<Day> days = daily.latestPerDay(userId, from, today);
        AnalysisProperties.Nutrients cfg = rules.props().dashboard().nutrients();

        if (days.isEmpty()) {
            return new Dashboard(range.code, range.label, from, today, hasAny, 0, null, MAX_SCORE, null, null, null,
                    null, List.of(), BASIS_GROUP_SHARE, cfg.note(), null, null, null);
        }

        // คะแนน: เฉลี่ยผลล่าสุดของแต่ละวัน (1 วัน = ค่าเดียว)
        Double score = HistoryService.average(days.stream().filter(d -> d.analysis().getTotalScore() != null)
                .map(d -> d.analysis().getTotalScore().doubleValue()).toList());
        Badge level = null;
        if (score != null) {
            Level l = rules.level((int) Math.round(score));
            level = new Badge(l.label(), l.tone());
        }

        // หมวดหมู่: จำนวนหมู่ต่อวัน (เฉลี่ย) + จุดทึบ = หมู่ที่พบบ่อยที่สุดตามจำนวนที่ปัดเศษ
        Map<String, Integer> daysPresent = new LinkedHashMap<>();
        rules.foodGroups().forEach(g -> daysPresent.put(g.key(), 0));
        List<Double> perDay = new ArrayList<>();
        for (Day d : days) {
            List<String> present = presentOf(d.analysis());
            perDay.add((double) present.size());
            present.forEach(k -> daysPresent.computeIfPresent(k, (key, n) -> n + 1));
        }
        Double groupCount = HistoryService.average(perDay);
        int filled = (int) Math.round(groupCount);
        List<FoodGroup> byFrequency = rules.foodGroups().stream()
                .sorted(Comparator.comparingInt((FoodGroup g) -> -daysPresent.get(g.key()))).toList();   // stable: ลำดับ config เมื่อเท่ากัน
        Set<String> filledKeys = new HashSet<>();
        for (int i = 0; i < filled && i < byFrequency.size(); i++) {
            if (daysPresent.get(byFrequency.get(i).key()) > 0) filledKeys.add(byFrequency.get(i).key());
        }
        List<GroupDot> dots = new ArrayList<>();
        for (boolean wantPresent : new boolean[]{true, false}) {
            for (FoodGroup g : rules.foodGroups()) {
                if (filledKeys.contains(g.key()) == wantPresent) {
                    dots.add(new GroupDot(g.key(), g.label(), wantPresent, daysPresent.get(g.key())));
                }
            }
        }
        Level gs = rules.props().dashboard().groupStatus().stream().filter(x -> filled >= x.min()).findFirst().orElse(null);

        // มื้อ + สัดส่วนหมู่อาหาร
        List<EatingAnalysisMeal> meals = days.stream().flatMap(d -> d.meals().stream()).toList();
        int m = meals.size();
        List<Nutrient> nutrients = new ArrayList<>();
        for (String key : cfg.order()) {
            String label = cfg.labels().getOrDefault(key, key);
            int n = (int) meals.stream().filter(x -> x.getFoodGroups() != null && x.getFoodGroups().contains(key)).count();
            Integer percent = m == 0 ? null : (int) Math.round(100.0 * n / m);
            Badge status = percent == null ? null
                    : percent >= cfg.enoughPercent() ? new Badge(cfg.enough().label(), cfg.enough().tone())
                    : new Badge(cfg.low().label(), cfg.low().tone());
            nutrients.add(new Nutrient(key, label, percent, "มี" + label + "ใน " + n + " จาก " + m + " มื้อ", status));
        }

        // คำแนะนำ: ผลล่าสุดในช่วง
        EatingAnalysis latest = days.get(days.size() - 1).analysis();
        return new Dashboard(range.code, range.label, from, today, hasAny, days.size(), score, MAX_SCORE, level,
                new FoodGroups(groupCount, rules.foodGroups().size(), dots),
                gs == null ? null : new Badge(gs.label(), gs.tone()), m, nutrients, BASIS_GROUP_SHARE, cfg.note(),
                latest.getId(), latest.getAdvice(), latest.getAdviceSource());
    }

    private static List<String> presentOf(EatingAnalysis a) {
        return a.getFoodGroups() == null ? List.of() : a.getFoodGroups().getOrDefault("present", List.of());
    }
}
