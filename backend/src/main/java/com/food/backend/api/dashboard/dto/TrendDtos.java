package com.food.backend.api.dashboard.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTO ของ GET /api/users/me/dashboard/trends — ส่วน "แนวโน้มของคุณ" ในหน้า Dashboard */
public final class TrendDtos {

    private TrendDtos() {
    }

    /** ระดับคะแนน (label/tone จาก analysis-rules.yml levels) */
    public record Level(String code, String label, String tone) {
    }

    /** 1 วันในช่วง (ครบทุกวัน): ไม่มีผลวิเคราะห์ → score/analysisId/level = null (กราฟเว้นว่าง ไม่นับเป็น 0) */
    public record Point(LocalDate date, Integer score, UUID analysisId, Level level) {
    }

    /** แถบสีพื้นหลังกราฟ: from..to (รวมปลาย) — tone good / fair / low */
    public record Band(int from, int to, String tone, String label) {
    }

    /** missedDays = จำนวนวันที่ขาดหมู่นี้ จาก recordedDays วันที่มีผลวิเคราะห์ในช่วง; labelWithExample เช่น "เกลือแร่ (ผัก)" */
    public record MissingGroup(String key, String label, String labelWithExample, int missedDays, int recordedDays) {
    }

    public record Recommendation(UUID id, String name, String menuName, String imageUrl, List<String> foodGroups) {
    }

    /**
     * points = ทุกวันในช่วง (เก่า → ใหม่); average = เฉลี่ยวันที่มีผล (ปัดเป็นจำนวนเต็ม, ไม่มี → null);
     * changeFromPrevious = average − ค่าเฉลี่ยช่วงก่อนหน้าที่ยาวเท่ากัน (ช่วงก่อนไม่มีข้อมูล → null);
     * enough = มีผลวิเคราะห์อย่างน้อย 2 วัน (ไม่ถึง → หน้าเว็บแสดง empty state);
     * mostMissedGroup = หมู่ที่ขาดบ่อยที่สุด (ไม่มีหมู่ไหนขาด → null) + recommendations 4 เมนูที่มีหมู่นั้น
     */
    public record Trends(int days, LocalDate from, LocalDate to, int maxScore, List<Point> points, int recordedDays,
                         boolean enough, Integer average, Integer changeFromPrevious, List<Band> bands,
                         List<MissingGroup> missingGroups, MissingGroup mostMissedGroup, List<Recommendation> recommendations) {
    }
}
