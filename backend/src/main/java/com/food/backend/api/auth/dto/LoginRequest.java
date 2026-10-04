package com.food.backend.api.auth.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.food.backend.api.auth.validation.ValidUsername;
import jakarta.validation.constraints.NotBlank;

/**
 * login ด้วย username (V4) หรืออีเมลถ้ามี "@" (บัญชีเก่า). รับ key "email" เป็น alias ไม่ให้ client เดิมพัง.
 * ตรวจแค่ไม่ว่าง + รูปแบบ username/อีเมล — ไม่บังคับกฎรหัสผ่าน 9 ตัว (บัญชีเก่าต้องล็อกอินได้).
 */
public record LoginRequest(
        @NotBlank(message = "กรุณากรอก Username") @ValidUsername(allowEmail = true)
        @JsonAlias("email") String username,
        @NotBlank(message = "กรุณากรอกรหัสผ่าน") String password,
        boolean rememberMe
) {
    public LoginRequest {
        username = username == null ? null : username.strip();
    }

    @Override
    public String toString() {
        return "LoginRequest[username=" + username + ", password=***, rememberMe=" + rememberMe + "]";
    }
}
