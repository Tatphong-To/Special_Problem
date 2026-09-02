package com.food.backend.domain.activity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ตาราง `user_activity_log` (Flyway V1) — SEARCH / VIEW / LIKE / SAVE / DISLIKE.
 * user_id / menu_id เป็น raw UUID (write-heavy, ไม่ navigate ผ่าน object graph — query แยกเมื่อต้องใช้).
 */
@Entity
@Table(name = "user_activity_log")
@Getter
@Setter
@NoArgsConstructor
public class UserActivityLog {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false)
    private UUID userId;

    @Column(name = "activity_type", nullable = false, length = 20)
    private String activityType;

    @Column(name = "menu_id", columnDefinition = "uuid")
    private UUID menuId;

    @Column(name = "search_query", columnDefinition = "text")
    private String searchQuery;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;
}
