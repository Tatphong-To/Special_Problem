package com.food.backend.api.admin;

import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.admin.AdminUserService;
import com.food.backend.service.admin.AdminUserService.UserPage;
import com.food.backend.service.admin.AdminUserService.UserRow;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * ผู้ใช้ (/admin/users): รายชื่อ (อีเมลปิดบางส่วน ไม่มีข้อมูลสุขภาพ/คะแนน), ระงับ / เปิดบัญชี, เปลี่ยน role — ต้องมีเหตุผล + audit log.
 * ระงับตัวเอง / ลด role หรือระงับแอดมินคนสุดท้าย → 409 ADMIN_RULE
 */
@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "Admin")
public class AdminUserController {

    public record StatusRequest(String action, String reason) {
    }

    public record RoleRequest(String role, String reason) {
    }

    private final AdminUserService users;

    public AdminUserController(AdminUserService users) {
        this.users = users;
    }

    /** q = username / อีเมล (บางส่วน); status = active | suspended; role = USER | ADMIN */
    @GetMapping
    public UserPage list(@AuthenticationPrincipal AuthPrincipal admin, @RequestParam(required = false) String q,
                         @RequestParam(required = false) String status, @RequestParam(required = false) String role,
                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return users.list(admin.userId(), q, status, role, page, size);
    }

    /** action = suspend | unsuspend */
    @PutMapping("/{id}/status")
    public UserRow status(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id, @RequestBody StatusRequest req) {
        return users.setStatus(admin.userId(), id, req.action(), req.reason());
    }

    /** role = USER | ADMIN */
    @PutMapping("/{id}/role")
    public UserRow role(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id, @RequestBody RoleRequest req) {
        return users.setRole(admin.userId(), id, req.role(), req.reason());
    }
}
