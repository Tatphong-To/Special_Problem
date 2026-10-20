package com.food.backend.api.admin;

import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.UserRepository;
import com.food.backend.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * ระบบแอดมิน: ทุก endpoint ใต้ /api/admin/** ต้องเป็น ADMIN (SecurityConfig — role อ่านจาก DB ทุกคำขอ).
 * /me = ตัวตนของแอดมินที่ login (หัวหน้าแอดมิน + route guard ของ frontend)
 */
@RestController
@Tag(name = "Admin", description = "ระบบแอดมิน (ต้องเป็น ADMIN — ไม่ login 401, ผู้ใช้ทั่วไป 403)")
public class AdminMeController {

    public record AdminMe(UUID id, String username, String displayName, String avatarUrl, String role) {
    }

    private final UserRepository users;

    public AdminMeController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/api/admin/me")
    public AdminMe me(@AuthenticationPrincipal AuthPrincipal principal) {
        var u = users.findById(principal.userId()).orElseThrow(() -> new NotFoundException("user"));
        return new AdminMe(u.getId(), u.getUsername(), u.getDisplayName(), u.getAvatarUrl(), u.getRole());
    }
}
