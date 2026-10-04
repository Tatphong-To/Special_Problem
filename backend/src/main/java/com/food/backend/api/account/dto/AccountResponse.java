package com.food.backend.api.account.dto;

import com.food.backend.domain.user.User;

import java.math.BigDecimal;
import java.util.UUID;

/** ข้อมูลหน้า "บัญชีของฉัน" — ไม่มีรหัสผ่าน/hash. ค่าที่ยังไม่มี = null (frontend แสดง "-") */
public record AccountResponse(
        UUID id,
        String username,
        String email,
        String displayName,
        Integer age,
        String gender,
        BigDecimal weightKg,
        BigDecimal heightCm,
        String avatarUrl
) {
    public static AccountResponse of(User u) {
        return new AccountResponse(u.getId(), u.getUsername(), u.getEmail(), u.getDisplayName(), u.getAge(),
                u.getGender(), strip(u.getWeightKg()), strip(u.getHeightCm()), u.getAvatarUrl());
    }

    /** NUMERIC(5,2) → 60.00 แสดงเป็น 60, 60.50 เป็น 60.5 */
    private static BigDecimal strip(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().scale() < 0 ? v.setScale(0) : v.stripTrailingZeros();
    }
}
