package com.food.backend.api.auth.dto;

import com.food.backend.api.auth.validation.ValidEmail;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyOtpRequest(
        @NotBlank(message = "กรุณากรอกอีเมล") @ValidEmail String email,
        @NotBlank(message = "กรุณากรอกรหัสยืนยัน")
        @Pattern(regexp = "\\d{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก")
        String otp
) {
    public VerifyOtpRequest {
        email = email == null ? null : email.strip();
    }

    @Override
    public String toString() {
        return "VerifyOtpRequest[email=" + email + ", otp=***]";
    }
}
