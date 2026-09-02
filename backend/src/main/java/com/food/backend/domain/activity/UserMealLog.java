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
 * ตาราง `user_meal_log` (Flyway V1) — มื้อที่กินจริง (ใช้คำนวณโภชนาการ).
 * user_id / menu_id เป็น raw UUID (write-heavy). menu_id nullable (กรอกเองไม่ผูกเมนู).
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

    @Column(name = "meal_type", length = 20)
    private String mealType; // breakfast, lunch, dinner, snack

    @Column(name = "consumed_date", nullable = false)
    private LocalDate consumedDate;

    @Column(name = "consumed_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime consumedAt;

    @Column(length = 20)
    private String source = "manual"; // manual, chat_suggested
}
