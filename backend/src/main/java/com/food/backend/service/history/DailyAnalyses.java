package com.food.backend.service.history;

import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.domain.analysis.EatingAnalysisMeal;
import com.food.backend.repository.EatingAnalysisMealRepository;
import com.food.backend.repository.EatingAnalysisRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * "ผลวิเคราะห์ล่าสุดของแต่ละวัน" (เฉพาะที่เสร็จแล้ว) ในช่วงวัน — ใช้ร่วมกันระหว่างหน้าประวัติกับ Dashboard
 * เพื่อให้ตัวเลขสองหน้าตรงกันเสมอ. วันที่ไม่มีผลวิเคราะห์ไม่อยู่ในรายการ
 */
@Component
public class DailyAnalyses {

    /** ผลวิเคราะห์ 1 วัน + เมนูที่ใช้วิเคราะห์ (เรียงตาม position) */
    public record Day(EatingAnalysis analysis, List<EatingAnalysisMeal> meals) {
        public LocalDate date() {
            return analysis.getAnalysisDate();
        }
    }

    private final EatingAnalysisRepository analyses;
    private final EatingAnalysisMealRepository meals;

    public DailyAnalyses(EatingAnalysisRepository analyses, EatingAnalysisMealRepository meals) {
        this.analyses = analyses;
        this.meals = meals;
    }

    /** เรียงจากวันเก่า → ใหม่ */
    @Transactional(readOnly = true)
    public List<Day> latestPerDay(UUID userId, LocalDate from, LocalDate to) {
        List<UUID> ids = analyses.findLatestIdPerDay(userId, from, to).stream().map(UUID::fromString).toList();
        if (ids.isEmpty()) return List.of();
        Map<UUID, List<EatingAnalysisMeal>> byAnalysis = meals.findByAnalysisIdInOrderByPosition(ids).stream()
                .collect(Collectors.groupingBy(EatingAnalysisMeal::getAnalysisId));
        return analyses.findAllById(ids).stream()
                .sorted(Comparator.comparing(EatingAnalysis::getAnalysisDate))
                .map(a -> new Day(a, byAnalysis.getOrDefault(a.getId(), List.of())))
                .toList();
    }
}
