package com.food.backend.api.admin;

import com.food.backend.service.admin.AdminAnalysisService;
import com.food.backend.service.admin.AdminAnalysisService.AnalysisOverview;
import com.food.backend.service.admin.AdminDataStatusService;
import com.food.backend.service.admin.AdminDataStatusService.DataStatus;
import com.food.backend.service.admin.AdminDataStatusService.Notification;
import com.food.backend.service.admin.AdminOverviewService;
import com.food.backend.service.admin.AdminOverviewService.Overview;
import com.food.backend.service.admin.AdminRange;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

/** หน้าหลักแอดมิน + ภาพรวมการวิเคราะห์: สถานะข้อมูล (อ่านอย่างเดียว), กระดิ่งเรื่องที่ต้องจัดการ, สถิติรวม */
@RestController
@Tag(name = "Admin")
public class AdminOverviewController {

    private final AdminDataStatusService dataStatus;
    private final AdminOverviewService overview;
    private final AdminAnalysisService analysis;
    private final Clock clock;

    public AdminOverviewController(AdminDataStatusService dataStatus, AdminOverviewService overview,
                                   AdminAnalysisService analysis, Clock clock) {
        this.dataStatus = dataStatus;
        this.overview = overview;
        this.analysis = analysis;
        this.clock = clock;
    }

    /** ภาพรวมการวิเคราะห์ (สถิติรวมไม่ระบุตัว) — from / to แบบเดียวกับ /overview */
    @GetMapping("/api/admin/analysis")
    public AnalysisOverview analysis(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return analysis.overview(AdminRange.parse(from, to, clock));
    }

    /** from / to = YYYY-MM-DD เวลาไทย รวมทั้งสองวัน (ไม่ส่ง = 7 วันล่าสุด; ผิดรูปแบบ / เกิน 366 วัน → 400) */
    @GetMapping("/api/admin/overview")
    public Overview overview(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return overview.overview(AdminRange.parse(from, to, clock));
    }

    @GetMapping("/api/admin/data-status")
    public DataStatus dataStatus() {
        return dataStatus.status();
    }

    @GetMapping("/api/admin/notifications")
    public List<Notification> notifications() {
        return dataStatus.notifications();
    }
}
