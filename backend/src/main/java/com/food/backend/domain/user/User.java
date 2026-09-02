package com.food.backend.domain.user;

import com.fasterxml.jackson.databind.JsonNode;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ตรงกับตาราง `users` (Flyway V1). โปรไฟล์/ความชอบด้านการแนะนำเมนูอยู่ตาราง
 * `user_preference` ต่างหาก — entity นี้จึงไม่มี field `preferences`.
 */
@Entity
@Table(name = "users")
@Getter
@Setter
public class User {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "display_name", length = 100)
    private String displayName;

    private Integer age;

    @Column(length = 20)
    private String gender;

    @Column(name = "height_cm", precision = 5, scale = 2)
    private BigDecimal heightCm;

    @Column(name = "weight_kg", precision = 5, scale = 2)
    private BigDecimal weightKg;

    @Column(name = "activity_level", length = 30)
    private String activityLevel; // sedentary, light, moderate, active

    @Column(name = "diet_goal", length = 50)
    private String dietGoal; // lose_weight, gain_muscle, maintain, control_diabetes

    @Column(name = "diet_type", length = 30)
    private String dietType; // vegan, vegetarian, halal, none

    @Type(JsonType.class)
    @Column(name = "allergies", columnDefinition = "jsonb")
    private JsonNode allergies; // ["shrimp", "peanut"]

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
