package com.food.backend.api.profile.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;

/** ข้อมูลโปรไฟล์ของผู้ใช้ที่ล็อกอินอยู่ + BMI (คำนวณสด, null ถ้าข้อมูลไม่ครบ). */
public record ProfileResponse(
        String email,
        String displayName,
        Integer age,
        String gender,
        String activityLevel,
        String dietGoal,
        String dietType,
        JsonNode allergies,
        BigDecimal heightCm,
        BigDecimal weightKg,
        BmiInfo bmi
) {
}
