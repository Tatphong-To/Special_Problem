package com.food.backend.api.auth.dto;

import com.food.backend.api.auth.validation.PasswordConfirmation;
import com.food.backend.api.auth.validation.PasswordsMatch;
import com.food.backend.api.auth.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

@PasswordsMatch
public record ResetPasswordRequest(
        @NotBlank(message = "คำขอรีเซ็ตรหัสผ่านไม่ถูกต้อง กรุณาเริ่มใหม่อีกครั้ง") String resetToken,
        @NotBlank(message = "กรุณากรอกรหัสผ่านใหม่") @ValidPassword String newPassword,
        @NotBlank(message = "กรุณายืนยันรหัสผ่าน") String confirmPassword
) implements PasswordConfirmation {

    @Override
    public String passwordToConfirm() {
        return newPassword;
    }

    @Override
    public String toString() {
        return "ResetPasswordRequest[resetToken=***, newPassword=***, confirmPassword=***]";
    }
}
