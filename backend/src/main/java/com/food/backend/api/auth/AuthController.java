package com.food.backend.api.auth;

import com.food.backend.api.auth.dto.LoginRequest;
import com.food.backend.api.auth.dto.RefreshRequest;
import com.food.backend.api.auth.dto.RegisterRequest;
import com.food.backend.api.auth.dto.TokenResponse;
import com.food.backend.service.auth.AuthService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "สมัคร / เข้าสู่ระบบ / refresh / logout — ไม่ต้องใส่ JWT")
@SecurityRequirements // public — ล้าง global bearerAuth requirement สำหรับทุก endpoint ใน controller นี้
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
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
}
