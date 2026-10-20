package com.food.backend.api.auth.dto;

import java.util.UUID;

/** ผลลัพธ์ของ register / login / refresh. expiresIn = อายุ access token (วินาที). ไม่มี password hash. */
public record TokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        UserInfo user
) {
    /** avatarUrl (V11) = รูปโปรไฟล์ใน navbar; null = ใช้ตัวอักษรแรกของ username. role (V19) = USER | ADMIN —
     *  ใช้แค่ซ่อน/แสดงลิงก์ "จัดการระบบ" (backend ตรวจสิทธิ์จาก DB ทุกคำขอ) */
    public record UserInfo(UUID id, String username, String email, String displayName, String avatarUrl, String role) {
    }

    public static TokenResponse bearer(String accessToken, String refreshToken, long expiresIn, UserInfo user) {
        return new TokenResponse(accessToken, refreshToken, "Bearer", expiresIn, user);
    }
}
