package com.food.backend.api.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** POST /api/users/me/password/verify-otp — อีเมลมาจากบัญชีที่ login อยู่ ไม่รับจาก request */
public record VerifyMyOtpRequest(
        @NotBlank(message = "กรุณากรอกรหัสยืนยัน")
        @Pattern(regexp = "\\d{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก")
        String otp
) {
    @Override
    public String toString() {
        return "VerifyMyOtpRequest[otp=***]";
    }
}
