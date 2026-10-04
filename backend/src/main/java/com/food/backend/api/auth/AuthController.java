package com.food.backend.api.auth;

import com.food.backend.api.auth.dto.ForgotPasswordRequest;
import com.food.backend.api.auth.dto.ForgotPasswordResponse;
import com.food.backend.api.auth.dto.LoginRequest;
import com.food.backend.api.auth.dto.MessageResponse;
import com.food.backend.api.auth.dto.RefreshRequest;
import com.food.backend.api.auth.dto.RegisterRequest;
import com.food.backend.api.auth.dto.ResetPasswordRequest;
import com.food.backend.api.auth.dto.TokenResponse;
import com.food.backend.api.auth.dto.VerifyOtpRequest;
import com.food.backend.api.auth.dto.VerifyOtpResponse;
import com.food.backend.service.auth.AuthService;
import com.food.backend.service.auth.PasswordResetService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "สมัคร / เข้าสู่ระบบ / refresh / logout / ลืมรหัสผ่าน — ไม่ต้องใส่ JWT")
@SecurityRequirements // public — ล้าง global bearerAuth requirement สำหรับทุก endpoint ใน controller นี้
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
    }

    // ---- ลืมรหัสผ่าน (OTP 6 หลักทางอีเมล) ----

    /**
     * 200 = ส่ง OTP แล้ว, 404 = ไม่พบอีเมล (error ที่ช่อง email), 503 = ส่งเมลไม่สำเร็จ,
     * 429 + Retry-After = ขอซ้ำก่อน cooldown / เกินโควตาต่ออีเมล / เกิน rate limit ต่อ IP (ดู error code).
     */
    @PostMapping("/forgot-password")
    public ForgotPasswordResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                                 HttpServletRequest http) {
        return passwordResetService.requestOtp(request.email(), http.getRemoteAddr());
    }

    @PostMapping("/verify-otp")
    public VerifyOtpResponse verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        return passwordResetService.verifyOtp(request.email(), request.otp());
    }

    @PostMapping("/reset-password")
    public MessageResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request);
        return new MessageResponse("เปลี่ยนรหัสผ่านสำเร็จ");
    }
}
