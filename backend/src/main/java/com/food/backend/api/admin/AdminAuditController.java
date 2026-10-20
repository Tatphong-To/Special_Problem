package com.food.backend.api.admin;

import com.food.backend.service.admin.AdminAuditService;
import com.food.backend.service.admin.AdminAuditService.AuditPage;
import com.food.backend.service.admin.AdminRange;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

/**
 * ประวัติการแก้ไข (/admin/audit): ทุกการแก้ของแอดมิน + ค่าก่อน/หลัง + เหตุผล. admin = id ของแอดมิน หรือ script;
 * type = USER | RECIPE | SETTING; action = ดู actions ในผลลัพธ์; from / to = ช่วงวันที่ (เวลาไทย) แบบเดียวกับหน้าอื่น
 */
@RestController
@Tag(name = "Admin")
public class AdminAuditController {

    private final AdminAuditService audit;
    private final Clock clock;

    public AdminAuditController(AdminAuditService audit, Clock clock) {
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping("/api/admin/audit")
    public AuditPage search(@RequestParam(required = false) String admin, @RequestParam(required = false) String type,
                            @RequestParam(required = false) String action, @RequestParam(required = false) String from,
                            @RequestParam(required = false) String to, @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "30") int size) {
        AdminRange r = AdminRange.parse(from, to, clock);
        return audit.search(admin, type, action, r.start(), r.end(), page, size);
    }
}
