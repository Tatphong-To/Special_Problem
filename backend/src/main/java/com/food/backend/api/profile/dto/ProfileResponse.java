package com.food.backend.api.profile.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.api.account.dto.AccountResponse;

import java.math.BigDecimal;

/**
 * ข้อมูลโปรไฟล์ของผู้ใช้ที่ล็อกอินอยู่ + BMI (คำนวณสด, null ถ้าข้อมูลไม่ครบ) — สูตร/เกณฑ์เดียวกับผลวิเคราะห์และ GET /api/users/me
 * (AnalysisRules.bmi, analysis-rules.yml): {value, category, tone}
 */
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
        AccountResponse.Bmi bmi
) {
}
