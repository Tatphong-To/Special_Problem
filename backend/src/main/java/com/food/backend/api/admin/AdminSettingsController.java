package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.admin.AppSettings;
import com.food.backend.service.admin.AppSettings.Setting;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * ตั้งค่า (/admin/settings): โควตาสุ่ม / แชต AI (1–100), การซ่อนเมนูที่ไม่ใช่มื้ออาหาร + ประเภทที่ซ่อน — มีผลทันที, คืนค่าเริ่มต้นได้,
 * บันทึก audit log. กฎการวิเคราะห์ (analysis-rules.yml) และ allergens.yml แสดงอย่างเดียว (แก้ผ่านเว็บไม่ได้)
 */
@RestController
@RequestMapping("/api/admin/settings")
@Tag(name = "Admin")
public class AdminSettingsController {

    public record ReadOnlyFile(String name, String description, String content) {
    }

    public record SettingsView(List<Setting> settings, List<ReadOnlyFile> readOnly) {
    }

    public record UpdateRequest(Map<String, JsonNode> values, String reason) {
    }

    public record ResetRequest(List<String> keys, String reason) {
    }

    private static final List<String[]> READ_ONLY = List.of(
            new String[]{"analysis-rules.yml", "กฎวิเคราะห์พฤติกรรมการกิน (BMI, คะแนน 4 ด้าน, ระดับ, แบบสอบถาม, คำแนะนำ)"},
            new String[]{"allergens.yml", "อาหารที่แพ้: ตัวเลือกมาตรฐาน + คำในวัตถุดิบที่ต้องตัด"});

    private final AppSettings settings;

    public AdminSettingsController(AppSettings settings) {
        this.settings = settings;
    }

    @GetMapping
    public SettingsView get() throws IOException {
        return view();
    }

    @PutMapping
    public SettingsView update(@AuthenticationPrincipal AuthPrincipal admin, @RequestBody UpdateRequest req) throws IOException {
        settings.update(admin.userId(), req.values(), req.reason());
        return view();
    }

    /** keys ว่าง = คืนค่าเริ่มต้นทุกค่าที่แก้ไว้ */
    @PostMapping("/reset")
    public SettingsView reset(@AuthenticationPrincipal AuthPrincipal admin, @RequestBody ResetRequest req) throws IOException {
        settings.reset(admin.userId(), req.keys(), req.reason());
        return view();
    }

    private SettingsView view() throws IOException {
        List<ReadOnlyFile> files = new java.util.ArrayList<>();
        for (String[] f : READ_ONLY) {
            var r = new ClassPathResource(f[0]);
            String text = r.exists() ? r.getContentAsString(StandardCharsets.UTF_8) : "(ไม่พบไฟล์)";
            files.add(new ReadOnlyFile(f[0], f[1], text));
        }
        return new SettingsView(settings.list(), files);
    }
}
