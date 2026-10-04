package com.food.backend.service.history;

import com.food.backend.api.common.PageResponse;
import com.food.backend.api.history.dto.HistoryDtos.AnalysisEntry;
import com.food.backend.api.history.dto.HistoryDtos.AnalysisStatus;
import com.food.backend.api.history.dto.HistoryDtos.FoodGroupMark;
import com.food.backend.api.history.dto.HistoryDtos.HistorySummary;
import com.food.backend.config.AnalysisProperties.Level;
import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.domain.analysis.EatingAnalysisMeal;
import com.food.backend.repository.EatingAnalysisMealRepository;
import com.food.backend.repository.EatingAnalysisRepository;
import com.food.backend.service.analysis.AnalysisRules;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * หน้าประวัติการใช้งาน — สรุปพฤติกรรมการกิน + ประวัติการวิเคราะห์ ของผู้ใช้คนเดียว (อ่านจาก eating_analysis).
 * ช่วงวันคิดตามเวลาไทย (Asia/Bangkok) จาก {@link Clock} — "วันนี้" ตัดที่เที่ยงคืนเวลาไทย.
 * <ul>
 *   <li>มื้อต่อวัน / คะแนนเฉลี่ย ใช้ "การวิเคราะห์ล่าสุดของแต่ละวัน" (ที่เสร็จแล้ว) เฉลี่ยเฉพาะวันที่มีการวิเคราะห์</li>
 *   <li>ตารางแสดงทุกการวิเคราะห์ที่เสร็จแล้ว เรียงจากล่าสุด สถานะตามระดับคะแนน (analysis-rules.yml)</li>
 * </ul>
 */
@Service
public class HistoryService {

    public static final ZoneId ZONE = AnalysisRules.ZONE;
    public static final int MAX_SCORE = 100;
    public static final int ANALYSES_PAGE_SIZE = 10;
    private static final LocalDate EPOCH = LocalDate.of(1970, 1, 1);

    private final EatingAnalysisRepository analyses;
    private final EatingAnalysisMealRepository meals;
    private final AnalysisRules rules;
    private final DailyAnalyses daily;
    private final Clock clock;

    public HistoryService(EatingAnalysisRepository analyses, EatingAnalysisMealRepository meals, AnalysisRules rules,
                          DailyAnalyses daily, Clock clock) {
        this.analyses = analyses;
        this.meals = meals;
        this.rules = rules;
        this.daily = daily;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public HistorySummary summary(UUID userId, HistoryRange range) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE);
        LocalDate from = range.from(today);
        List<DailyAnalyses.Day> days = daily.latestPerDay(userId, from == null ? EPOCH : from, today);
        Double meals = average(days.stream().map(d -> (double) d.meals().size()).toList());
        Double score = average(days.stream().filter(d -> d.analysis().getTotalScore() != null)
                .map(d -> d.analysis().getTotalScore().doubleValue()).toList());
        return new HistorySummary(range.code(), range.label(), from, today, meals, score, MAX_SCORE);
    }

    /** เรียงจากล่าสุด ครั้งละ 10 แถว */
    @Transactional(readOnly = true)
    public PageResponse<AnalysisEntry> analyses(UUID userId, HistoryRange range, Integer page) {
        int p = page == null || page < 0 ? 0 : page;
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE);
        LocalDate from = range.from(today);
        Page<EatingAnalysis> rows = analyses.findDoneBetween(userId, com.food.backend.domain.analysis.AnalysisStatus.DONE,
                from == null ? EPOCH : from, today, PageRequest.of(p, ANALYSES_PAGE_SIZE));
        Map<UUID, Long> mealCount = meals.findByAnalysisIdInOrderByPosition(rows.map(EatingAnalysis::getId).toList())
                .stream().collect(Collectors.groupingBy(EatingAnalysisMeal::getAnalysisId, Collectors.counting()));
        return PageResponse.of(rows, a -> entry(a, mealCount.getOrDefault(a.getId(), 0L).intValue()));
    }

    private AnalysisEntry entry(EatingAnalysis a, int itemCount) {
        List<String> present = a.getFoodGroups() == null ? List.of() : a.getFoodGroups().getOrDefault("present", List.of());
        List<FoodGroupMark> groups = rules.foodGroups().stream()
                .map(g -> new FoodGroupMark(g.key(), g.label(), present.contains(g.key()))).toList();
        Level level = a.getLevel() == null ? null : rules.levelByCode(a.getLevel());
        AnalysisStatus status = level == null ? null : new AnalysisStatus(level.code(), level.label(), level.tone());
        return new AnalysisEntry(a.getId(), a.getAnalysisDate(), itemCount, groups,
                a.getTotalScore() == null ? null : a.getTotalScore().doubleValue(), MAX_SCORE, status, null);
    }

    /** ค่าเฉลี่ยทศนิยม 1 ตำแหน่ง — ไม่มีข้อมูล → null */
    public static Double average(List<Double> values) {
        if (values.isEmpty()) return null;
        double sum = values.stream().mapToDouble(Double::doubleValue).sum();
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(values.size()), 1, RoundingMode.HALF_UP).doubleValue();
    }
}
