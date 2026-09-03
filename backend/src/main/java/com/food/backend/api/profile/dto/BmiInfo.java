package com.food.backend.api.profile.dto;

import com.food.backend.service.profile.BmiCategory;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** BMI ที่คำนวณ on-the-fly จาก height/weight ใน users. null ถ้าข้อมูลไม่ครบ. */
public record BmiInfo(
        BigDecimal value,
        String category,          // BmiCategory name
        String categoryLabelTh,
        String basis,             // "asia"
        String disclaimer
) {

    private static final String DISCLAIMER =
            "ค่า BMI เป็นเพียงข้อมูลอ้างอิงเบื้องต้น ไม่ใช่คำวินิจฉัยหรือคำแนะนำทางการแพทย์";

    /** null ถ้า height/weight ว่างหรือ &le; 0. */
    public static BmiInfo from(BigDecimal heightCm, BigDecimal weightKg) {
        if (heightCm == null || weightKg == null
                || heightCm.signum() <= 0 || weightKg.signum() <= 0) {
            return null;
        }
        BigDecimal heightM = heightCm.movePointLeft(2);
        BigDecimal bmi = weightKg.divide(heightM.multiply(heightM), 4, RoundingMode.HALF_UP)
                .setScale(1, RoundingMode.HALF_UP);
        BmiCategory cat = BmiCategory.classify(bmi);
        return new BmiInfo(bmi, cat.name(), cat.labelTh(), "asia", DISCLAIMER);
    }
}
