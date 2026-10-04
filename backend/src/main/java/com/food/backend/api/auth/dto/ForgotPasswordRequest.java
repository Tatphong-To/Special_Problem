package com.food.backend.api.auth.dto;

import com.food.backend.api.auth.validation.ValidEmail;
import jakarta.validation.constraints.NotBlank;

public record ForgotPasswordRequest(
        @NotBlank(message = "กรุณากรอกอีเมล") @ValidEmail String email
) {
    public ForgotPasswordRequest {
        email = email == null ? null : email.strip();
    }
}
