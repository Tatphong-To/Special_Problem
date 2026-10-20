package com.food.backend.api.admin;

import com.food.backend.service.admin.AdminDataStatusService;
import com.food.backend.service.admin.AdminDataStatusService.DataStatus;
import com.food.backend.service.admin.AdminDataStatusService.Notification;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** หน้าหลักแอดมิน: สถานะข้อมูล (อ่านอย่างเดียว) + กระดิ่งเรื่องที่ต้องจัดการ */
@RestController
@Tag(name = "Admin")
public class AdminOverviewController {

    private final AdminDataStatusService dataStatus;

    public AdminOverviewController(AdminDataStatusService dataStatus) {
        this.dataStatus = dataStatus;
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
