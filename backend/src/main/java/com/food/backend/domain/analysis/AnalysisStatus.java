package com.food.backend.domain.analysis;

/**
 * สถานะงานวิเคราะห์ — step = ขั้นที่กำลังทำ (0 รอ, 1 หมู่อาหาร, 2 ความเสี่ยง/คะแนน, 3 สรุปผล/คำแนะนำ)
 */
public enum AnalysisStatus {
    PENDING(0), FOOD_GROUPS(1), RISK(2), SUMMARY(3), DONE(3), FAILED(0);

    private final int step;

    AnalysisStatus(int step) {
        this.step = step;
    }

    public int step() {
        return step;
    }

    public boolean finished() {
        return this == DONE || this == FAILED;
    }
}
