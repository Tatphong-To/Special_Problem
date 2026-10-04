package com.food.backend.api.account.dto;

import com.food.backend.api.auth.validation.PasswordConfirmation;
import com.food.backend.api.auth.validation.PasswordsMatch;
import com.food.backend.api.auth.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

/**
 * POST /api/users/me/password/reset — resetToken จากขั้นยืนยัน OTP (ต้องเป็นของผู้ใช้คนนี้).
 * {@code refreshToken} = refresh token ของ session ที่กำลังใช้ (ไม่บังคับ) — ทุก session อื่นถูก revoke แต่ตัวนี้ใช้ต่อได้.
 */
@PasswordsMatch
public record ResetMyPasswordRequest(
        @NotBlank(message = "คำขอเปลี่ยนรหัสผ่านไม่ถูกต้อง กรุณาเริ่มใหม่อีกครั้ง") String resetToken,
        @NotBlank(message = "กรุณากรอกรหัสผ่านใหม่") @ValidPassword String newPassword,
        @NotBlank(message = "กรุณายืนยันรหัสผ่าน") String confirmPassword,
        String refreshToken
) implements PasswordConfirmation {

    @Override
    public String passwordToConfirm() {
        return newPassword;
    }

    @Override
    public String toString() {
        return "ResetMyPasswordRequest[resetToken=***, newPassword=***, confirmPassword=***, refreshToken=***]";
    }
}
