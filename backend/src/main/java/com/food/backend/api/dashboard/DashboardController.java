package com.food.backend.api.dashboard;

import com.food.backend.api.dashboard.dto.DashboardDtos.Dashboard;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.api.dashboard.dto.TrendDtos.Trends;
import com.food.backend.service.dashboard.DashboardService;
import com.food.backend.service.dashboard.TrendsService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** หน้า Dashboard — ต้อง login, คืนเฉพาะข้อมูลของผู้ใช้ใน token. range = 1d | 7d (ไม่ส่ง = 1d, ค่าอื่น = 400) */
@RestController
@Tag(name = "Dashboard", description = "สรุปผลโภชนาการจากผลวิเคราะห์ (ราย วัน / 7 วัน)")
public class DashboardController {

    private final DashboardService service;
    private final TrendsService trends;

    public DashboardController(DashboardService service, TrendsService trends) {
        this.service = service;
        this.trends = trends;
    }

    /** "แนวโน้มของคุณ": days = 7 | 30 (ไม่ส่ง = 7, ค่าอื่น = 400) */
    @GetMapping("/api/users/me/dashboard/trends")
    public Trends trends(@AuthenticationPrincipal AuthPrincipal principal, @RequestParam(required = false) Integer days) {
        return trends.trends(principal.userId(), TrendsService.parseDays(days));
    }

    @GetMapping("/api/users/me/dashboard")
    public Dashboard dashboard(@AuthenticationPrincipal AuthPrincipal principal,
                               @RequestParam(required = false) String range) {
        return service.dashboard(principal.userId(), DashboardService.Range.parse(range));
    }
}
