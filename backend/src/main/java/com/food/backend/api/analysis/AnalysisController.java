package com.food.backend.api.analysis;

import com.food.backend.api.analysis.dto.AnalysisDtos.*;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.analysis.AnalysisService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/**
 * วิเคราะห์พฤติกรรมการกิน (ต้อง login ทุก endpoint — ไม่มี token = 401). ผลของคนอื่น = 404.
 * POST สร้างงานแบบ async → poll GET /{id}/status ทุก ~1.5 วิ จน DONE / FAILED → GET /{id}
 */
@RestController
@RequestMapping("/api/analyses")
@Tag(name = "Analysis", description = "วิเคราะห์พฤติกรรมการกินจากเมนูที่ถูกใจ + แบบสอบถาม (คะแนนด้วยโค้ด, คำแนะนำจาก LLM)")
public class AnalysisController {

    private final AnalysisService service;

    public AnalysisController(AnalysisService service) {
        this.service = service;
    }

    /** หมู่อาหาร แบบสอบถาม และช่วงวันที่เลือกได้ (หน้าเว็บวาดตามนี้) */
    @GetMapping("/config")
    public AnalysisConfig config() {
        return service.config();
    }

    /** รายการมื้อของวันนั้น (เวลาไทย): ถูกใจ + เพิ่มเอง − ที่ลบ, มื้อ + หมู่อาหาร + ภาพรวม 5 หมู่; ไม่ส่ง date = วันนี้ */
    @GetMapping("/review")
    public Review review(@AuthenticationPrincipal AuthPrincipal principal,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.review(principal.userId(), date);
    }

    /** เพิ่มเมนูที่กิน (ไม่เกิน manual-meals-per-day ต่อวัน; เมนูเดียวกันมื้อเดียวกันซ้ำ → 400) → รายการของวันนั้น */
    @PostMapping("/review/meals")
    @ResponseStatus(HttpStatus.CREATED)
    public Review addMeal(@AuthenticationPrincipal AuthPrincipal principal, @Valid @RequestBody AddMealRequest req) {
        return service.addMeal(principal.userId(), req);
    }

    /** เปลี่ยนมื้อ / เลิกทำการลบ (excluded=false); รายการของคนอื่น → 404 */
    @PatchMapping("/review/meals/{itemId}")
    public Review updateMeal(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID itemId,
                             @RequestBody UpdateMealRequest req) {
        return service.updateMeal(principal.userId(), itemId, req);
    }

    /** ลบออกจากรายการ ("ไม่ได้กิน") — เมนูที่ถูกใจยังถูกใจอยู่ */
    @DeleteMapping("/review/meals/{itemId}")
    public Review removeMeal(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID itemId) {
        return service.removeMeal(principal.userId(), itemId);
    }

    /** การ์ดสรุปหน้าแรก */
    @GetMapping("/latest-summary")
    public LatestSummary latestSummary(@AuthenticationPrincipal AuthPrincipal principal) {
        return service.latestSummary(principal.userId());
    }

    /** เกินโควตาต่อวัน → 429 ANALYSIS_DAILY_LIMIT; ไม่มีเมนูในวันนั้น / ตอบไม่ครบ → 400 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@AuthenticationPrincipal AuthPrincipal principal, @Valid @RequestBody CreateAnalysisRequest req) {
        return service.create(principal.userId(), req);
    }

    @GetMapping("/{id}/status")
    public Status status(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        return service.status(principal.userId(), id);
    }

    @PostMapping("/{id}/retry")
    public Status retry(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        return service.retry(principal.userId(), id);
    }

    @GetMapping("/{id}")
    public Result result(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        return service.result(principal.userId(), id);
    }
}
