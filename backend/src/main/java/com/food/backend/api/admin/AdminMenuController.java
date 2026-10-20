package com.food.backend.api.admin;

import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.admin.AdminMenuQueryService;
import com.food.backend.service.admin.AdminMenuQueryService.Filter;
import com.food.backend.service.admin.AdminMenuQueryService.MenuDetail;
import com.food.backend.service.admin.AdminMenuQueryService.MenuPage;
import com.food.backend.service.admin.AdminMenuService;
import com.food.backend.service.admin.ImageCredits;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * ข้อมูลอาหาร (/admin/menus): ตารางเมนู, ซ่อน/เปิด, ชื่อสั้น/tag, รูป + เครดิต, ย้อนกลับเป็นค่าต้นทาง —
 * ทุกการแก้เป็นชั้นทับ (recipe_override) ไม่แก้ตาราง recipe และบันทึก audit log
 */
@RestController
@RequestMapping("/api/admin/menus")
@Tag(name = "Admin")
public class AdminMenuController {

    public record VisibilityRequest(String action, String reason) {
    }

    public record DisplayRequest(String shortName, List<String> tags, String reason) {
    }

    public record RevertRequest(List<String> parts, String reason) {
    }

    private final AdminMenuQueryService query;
    private final AdminMenuService menus;

    public AdminMenuController(AdminMenuQueryService query, AdminMenuService menus) {
        this.query = query;
        this.menus = menus;
    }

    /**
     * status = recommended | hidden | admin-hidden | admin-shown | non-meal | suspect | edited; image = has | none;
     * sort = name (ค่าเริ่มต้น) | popular | updated
     */
    @GetMapping
    public MenuPage list(@RequestParam(required = false) String q, @RequestParam(required = false) String type,
                         @RequestParam(required = false) String status, @RequestParam(required = false) String image,
                         @RequestParam(required = false) String sort, @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size) {
        return query.list(new Filter(q, type, status, image, sort, page, size));
    }

    @GetMapping("/{id}")
    public MenuDetail detail(@PathVariable UUID id) {
        return query.detail(id);
    }

    /** action = hide | show (ต้องมีเหตุผล) */
    @PutMapping("/{id}/visibility")
    public MenuDetail visibility(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id,
                                 @RequestBody VisibilityRequest req) {
        menus.setVisibility(admin.userId(), id, req.action(), req.reason());
        return query.detail(id);
    }

    /** ชื่อสั้น / tag — null หรือเท่าค่าต้นทาง = ใช้ค่าต้นทาง */
    @PutMapping("/{id}/display")
    public MenuDetail display(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id,
                              @RequestBody DisplayRequest req) {
        menus.updateDisplay(admin.userId(), id, req.shortName(), req.tags(), req.reason());
        return query.detail(id);
    }

    /** รูป (JPEG/PNG/WebP ≤ 5MB, ไม่ส่ง = แก้เครดิตอย่างเดียว) + เครดิต (site, url, photographer, license) */
    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MenuDetail image(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id,
                            @RequestPart(value = "file", required = false) MultipartFile file,
                            @RequestParam(required = false) String site, @RequestParam(required = false) String url,
                            @RequestParam(required = false) String photographer,
                            @RequestParam(required = false) String license,
                            @RequestParam(required = false) String reason) throws IOException {
        AdminMenuService.Upload upload = file == null || file.isEmpty() ? null
                : new AdminMenuService.Upload(file.getBytes(), file.getOriginalFilename(), file.getContentType());
        menus.updateImage(admin.userId(), id, upload, new ImageCredits.Input(site, url, photographer, license), reason);
        return query.detail(id);
    }

    /** parts ⊆ {visibility, display, image} (ว่าง = ทั้งหมด) */
    @PostMapping("/{id}/revert")
    public MenuDetail revert(@AuthenticationPrincipal AuthPrincipal admin, @PathVariable UUID id,
                             @RequestBody RevertRequest req) {
        menus.revert(admin.userId(), id, req.parts(), req.reason());
        return query.detail(id);
    }
}
