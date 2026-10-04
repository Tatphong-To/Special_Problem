package com.food.backend.api.dashboard.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * DTO ของ GET /api/users/me/dashboard — ค่าที่ไม่มีข้อมูล = null (หน้าเว็บแสดง "-").
 * nutrients ส่ง {key, label, percent, detailText, status} พร้อม basis → สลับเป็นปริมาณสารอาหารจริงภายหลังได้โดยไม่ต้องแก้หน้าเว็บ
 */
public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record Badge(String label, String tone) {
    }

    /** present = จุดทึบ; daysPresent = จำนวนวันที่มีหมู่นี้ในช่วง (1 วัน = 0/1) */
    public record GroupDot(String key, String label, boolean present, int daysPresent) {
    }

    /** count = จำนวนหมู่ (1 วัน) หรือค่าเฉลี่ยต่อวัน ทศนิยม 1 ตำแหน่ง (7 วัน); dots เรียงหมู่ที่มีก่อน */
    public record FoodGroups(Double count, int max, List<GroupDot> dots) {
    }

    /** percent 0-100 (ไม่มีมื้อ → null) */
    public record Nutrient(String key, String label, Integer percent, String detailText, Badge status) {
    }

    /**
     * @param hasAnyAnalysis  เคยวิเคราะห์สำเร็จอย่างน้อย 1 ครั้ง (ทุกช่วง) — false = empty state ทั้งหน้า
     * @param daysWithData    จำนวนวันในช่วงที่มีผลวิเคราะห์
     * @param score           คะแนนรวม (1 วัน = ล่าสุดของวันนี้, 7 วัน = เฉลี่ยของผลล่าสุดแต่ละวัน ทศนิยม 1 ตำแหน่ง)
     * @param mealCount       จำนวนเมนูที่ใช้วิเคราะห์ (7 วัน = รวมทุกวัน)
     * @param nutrientBasis   food-group-share (ตอนนี้) | nutrient-amount (เมื่อมีข้อมูลสารอาหารจริง)
     * @param latestAnalysisId ผลวิเคราะห์ล่าสุดในช่วง (คำแนะนำ + ลิงก์ "ดูผลวิเคราะห์")
     */
    public record Dashboard(String range, String rangeLabel, LocalDate from, LocalDate to, boolean hasAnyAnalysis,
                            int daysWithData, Double score, int maxScore, Badge level, FoodGroups foodGroups,
                            Badge groupStatus, Integer mealCount, List<Nutrient> nutrients, String nutrientBasis,
                            String nutrientNote, UUID latestAnalysisId, String advice, String adviceSource) {
    }
}
