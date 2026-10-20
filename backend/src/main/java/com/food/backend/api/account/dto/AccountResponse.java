package com.food.backend.api.account.dto;

import com.food.backend.config.AnalysisProperties.BmiCategory;
import com.food.backend.service.allergy.Allergies;
import com.food.backend.domain.user.User;
import com.food.backend.service.analysis.AnalysisRules;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * ข้อมูลหน้า "บัญชีของฉัน" — ไม่มีรหัสผ่าน/hash. ค่าที่ยังไม่มี = null (frontend แสดง "-").
 * allergies = อาหารที่แพ้ {keys, custom} (ไม่มี → ว่างทั้งคู่ ไม่ใช่ null).
 * bmi = จากน้ำหนัก/ส่วนสูงในโปรไฟล์ ด้วยสูตร/เกณฑ์เดียวกับผลวิเคราะห์ (AnalysisRules, analysis-rules.yml) — ไม่มีค่าใดค่าหนึ่ง → null;
 * bmiScale = เกณฑ์ทั้งหมด (หน้าเว็บจัดระดับค่าที่คำนวณขณะพิมพ์). สองช่องนี้ต่อท้าย — client เดิมไม่กระทบ.
 * role (V19) = USER | ADMIN — navbar ใช้แสดงลิงก์ "จัดการระบบ"
 */
public record AccountResponse(
        UUID id,
        String username,
        String email,
        String displayName,
        Integer age,
        String gender,
        BigDecimal weightKg,
        BigDecimal heightCm,
        String avatarUrl,
        Allergies allergies,
        Bmi bmi,
        List<BmiCategory> bmiScale,
        String role
) {
    /** value ทศนิยม 1 ตำแหน่ง, category = ป้ายระดับ, tone = good / warn / bad */
    public record Bmi(BigDecimal value, String category, String tone) {
    }

    public static AccountResponse of(User u, AnalysisRules rules) {
        AnalysisRules.Bmi b = rules.bmiOrNull(u.getWeightKg(), u.getHeightCm());
        return new AccountResponse(u.getId(), u.getUsername(), u.getEmail(), u.getDisplayName(), u.getAge(),
                u.getGender(), strip(u.getWeightKg()), strip(u.getHeightCm()), u.getAvatarUrl(),
                Allergies.parse(u.getAllergies(), null),
                b == null ? null : new Bmi(b.value(), b.category(), b.tone()), rules.bmiScale(), u.getRole());
    }

    /** NUMERIC(5,2) → 60.00 แสดงเป็น 60, 60.50 เป็น 60.5 */
    private static BigDecimal strip(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().scale() < 0 ? v.setScale(0) : v.stripTrailingZeros();
    }
}
