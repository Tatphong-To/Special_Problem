package com.food.backend.api.profile.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * PATCH /api/profile/me — ทุก field เป็น optional: ส่งมา (non-null) = อัปเดต, ไม่ส่ง/null = คงเดิม.
 * ล้าง allergies โดยส่ง []. ไม่มี email / password ที่นี่.
 */
public record UpdateProfileRequest(
        @Size(max = 100) String displayName,
        @Min(1) @Max(120) Integer age,
        @Size(max = 20) String gender,
        @Size(max = 30) String activityLevel,
        @Size(max = 50) String dietGoal,
        @Size(max = 30) String dietType,
        JsonNode allergies,
        @DecimalMin("50.0") @DecimalMax("300.0") BigDecimal heightCm,
        @DecimalMin("10.0") @DecimalMax("500.0") BigDecimal weightKg
) {
}
