package com.food.backend.service.profile;

import java.math.BigDecimal;

/**
 * เกณฑ์ BMI แบบ WHO Asia-Pacific (ใช้กันในไทย) — <b>ไม่ใช่</b> เกณฑ์ WHO สากล (25 / 30).
 *   &lt; 18.5   UNDERWEIGHT (น้ำหนักน้อย / ผอม)
 *   18.5–22.9  NORMAL      (ปกติ)
 *   23.0–24.9  OVERWEIGHT  (ท้วม / น้ำหนักเกิน)
 *   ≥ 25.0     OBESE       (อ้วน)
 */
public enum BmiCategory {

    UNDERWEIGHT("น้ำหนักน้อย"),
    NORMAL("ปกติ"),
    OVERWEIGHT("ท้วม"),
    OBESE("อ้วน");

    private final String labelTh;

    BmiCategory(String labelTh) {
        this.labelTh = labelTh;
    }

    public String labelTh() {
        return labelTh;
    }

    public static BmiCategory classify(BigDecimal bmi) {
        double v = bmi.doubleValue();
        if (v < 18.5) return UNDERWEIGHT;
        if (v < 23.0) return NORMAL;
        if (v < 25.0) return OVERWEIGHT;
        return OBESE;
    }
}
