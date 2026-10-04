package com.food.backend.api.auth.dto;

import com.food.backend.api.auth.validation.PasswordConfirmation;
import com.food.backend.api.auth.validation.PasswordsMatch;
import com.food.backend.api.auth.validation.ValidEmail;
import com.food.backend.api.auth.validation.ValidPassword;
import com.food.backend.api.auth.validation.ValidUsername;
import jakarta.validation.constraints.NotBlank;

import java.util.Locale;

/**
 * สมัครด้วย username + email. กฎอยู่ที่ CredentialRules, ข้อความไทยโชว์ใต้ช่องได้ตรงๆ.
 * username/email ถูก trim (email → lower-case) ก่อน validate ใน compact constructor; password ไม่ trim.
 */
@PasswordsMatch
public record RegisterRequest(
        @NotBlank(message = "กรุณากรอก Username") @ValidUsername String username,
        @NotBlank(message = "กรุณากรอกอีเมล") @ValidEmail String email,
        @NotBlank(message = "กรุณากรอกรหัสผ่าน") @ValidPassword String password,
        @NotBlank(message = "กรุณายืนยันรหัสผ่าน") String confirmPassword,
        boolean rememberMe
) implements PasswordConfirmation {

    public RegisterRequest {
        username = username == null ? null : username.strip();
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @Override
    public String passwordToConfirm() {
        return password;
    }

    /** ไม่ให้ password หลุดลง log ถ้ามีใคร log request นี้ */
    @Override
    public String toString() {
        return "RegisterRequest[username=" + username + ", email=" + email
                + ", password=***, confirmPassword=***, rememberMe=" + rememberMe + "]";
    }
}
