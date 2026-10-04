package com.food.backend.api.history;

import com.food.backend.api.common.PageResponse;
import com.food.backend.api.history.dto.HistoryDtos.AnalysisEntry;
import com.food.backend.api.history.dto.HistoryDtos.HistorySummary;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.history.HistoryRange;
import com.food.backend.service.history.HistoryService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * ประวัติการใช้งาน (ต้อง login — ไม่มี token ได้ 401) คืนเฉพาะข้อมูลของผู้ใช้ใน token.
 * range = today | 7d | 30d | all (ไม่ส่ง = 7d, ค่าอื่น = 400)
 */
@RestController
@RequestMapping("/api/users/me/history")
@Tag(name = "History", description = "สรุปพฤติกรรมการกิน + ประวัติการวิเคราะห์ของผู้ใช้")
public class HistoryController {

    private final HistoryService service;

    public HistoryController(HistoryService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    public HistorySummary summary(@AuthenticationPrincipal AuthPrincipal principal,
                                  @RequestParam(required = false) String range) {
        return service.summary(principal.userId(), HistoryRange.parse(range));
    }

    /** เรียงจากล่าสุด, page เริ่ม 0, ครั้งละ 10 แถว */
    @GetMapping("/analyses")
    public PageResponse<AnalysisEntry> analyses(@AuthenticationPrincipal AuthPrincipal principal,
                                                @RequestParam(required = false) String range,
                                                @RequestParam(required = false) Integer page) {
        return service.analyses(principal.userId(), HistoryRange.parse(range), page);
    }
}
