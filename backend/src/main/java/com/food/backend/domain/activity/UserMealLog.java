package com.food.backend.domain.activity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ตาราง `user_meal_log` (Flyway V1, V16) — รายการมื้อที่ผู้ใช้แก้ในหน้าตรวจสอบเมนู (/analysis/review):
 * MANUAL = เมนูที่เพิ่มเอง, LIKE = แถวแก้ไขของเมนูที่ถูกใจ (likeId; excluded = ลบออกจากรายการ, mealSlot null = ตามเวลาที่กด).
 * user_id / menu_id เป็น raw UUID (write-heavy). menu_id nullable (เมนูถูกลบภายหลัง → SET NULL).
 */
@Entity
@Table(name = "user_meal_log")
@Getter
@Setter
@NoArgsConstructor
public class UserMealLog {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false)
    private UUID userId;

    @Column(name = "menu_id", columnDefinition = "uuid")
    private UUID menuId;

    @Column(name = "custom_food_name", length = 255)
    private String customFoodName;

    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal servings = BigDecimal.ONE;

    @Column(name = "meal_slot", length = 20)
    private String mealSlot; // key จาก analysis-rules.yml meal-slots (breakfast, lunch, dinner, late)

    @Column(name = "consumed_date", nullable = false)
    private LocalDate consumedDate;

    @Column(name = "consumed_at", nullable = false, updatable = false)
    private OffsetDateTime consumedAt;

    @Column(nullable = false, length = 20)
    private String source = MANUAL; // LIKE, MANUAL, CHAT_SUGGESTED

    @Column(nullable = false)
    private boolean excluded;

    @Column(name = "like_id", columnDefinition = "uuid")
    private UUID likeId;

    public static final String LIKE = "LIKE";
    public static final String MANUAL = "MANUAL";
}
