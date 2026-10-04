package com.food.backend.api.history.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * DTO ของหน้าประวัติการใช้งาน (/api/users/me/history/*). ค่าที่ไม่มีข้อมูล = null (frontend แสดง "-") — ห้ามใส่ค่าแต่ง.
 * ข้อมูลมาจากผลวิเคราะห์ (eating_analysis). หมู่อาหาร / สถานะ ส่งชื่อ + สีมาจาก backend หน้าเว็บแค่วาดตามที่ได้รับ.
 */
public final class HistoryDtos {

    private HistoryDtos() {
    }

    /**
     * @param range          รหัสช่วง (today / 7d / 30d / all)
     * @param rangeLabel     ข้อความช่วง เช่น "7 วันล่าสุด"
     * @param from           วันแรกของช่วง (เวลาไทย) — all → null
     * @param to             วันสุดท้าย (วันนี้ตามเวลาไทย)
     * @param avgMealsPerDay มื้อเฉลี่ยต่อวัน (จำนวนเมนูของการวิเคราะห์ล่าสุดแต่ละวัน) ทศนิยม 1 ตำแหน่ง — ไม่มี → null
     * @param avgScore       คะแนนรวมเฉลี่ย (การวิเคราะห์ล่าสุดแต่ละวัน) ทศนิยม 1 ตำแหน่ง — ไม่มี → null
     * @param maxScore       คะแนนเต็ม (แสดง "/100")
     */
    public record HistorySummary(String range, String rangeLabel, LocalDate from, LocalDate to,
                                 Double avgMealsPerDay, Double avgScore, int maxScore) {
    }

    /**
     * หนึ่งแถวในตาราง "ประวัติการวิเคราะห์".
     *
     * @param recordedDate วันที่บันทึก (เวลาไทย)
     * @param itemCount    จำนวนรายการอาหารที่บันทึก — ไม่ทราบ → null
     * @param foodGroups   หมู่อาหารตามลำดับที่ให้แสดง (มี/ขาด) — ไม่ทราบ → ว่าง
     * @param score        คะแนนพฤติกรรมการกิน — ไม่ทราบ → null
     * @param status       ป้ายสถานะ — ไม่ทราบ → null
     * @param note         คำอธิบายสั้น (เช่นจาก LLM) — ไม่มี → null
     */
    public record AnalysisEntry(UUID id, LocalDate recordedDate, Integer itemCount, List<FoodGroupMark> foodGroups,
                                Double score, int maxScore, AnalysisStatus status, String note) {
    }

    /** @param key รหัสหมู่ (เช่น protein), label ชื่อที่แสดงใน tooltip/aria */
    public record FoodGroupMark(String key, String label, boolean present) {
    }

    /** @param tone สีของป้าย: good (เขียว) / warn (เหลือง) / bad (แดง) / neutral (เทา) */
    public record AnalysisStatus(String code, String label, String tone) {
    }
}
