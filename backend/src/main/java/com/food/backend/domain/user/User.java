package com.food.backend.domain.user;

import com.fasterxml.jackson.databind.JsonNode;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * ตรงกับตาราง `users` (Flyway V1). ความชอบจาก pop-up "สุ่มเมนู" อยู่ที่ {@code food_preferences} (V9);
 * ตาราง `user_preference` (V1) ยังไม่ได้ใช้.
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

    // unique แบบไม่สนตัวพิมพ์ = index lower(username) ใน V4 (JPA บรรยายไม่ได้); V5 จำกัด 20 ตัว a-z A-Z 0-9
    @Column(nullable = false, length = 20)
    private String username;

    // V4: nullable — สมัครด้วย username ล้วนได้ (email ไว้ใช้กับ forgot-password ภายหลัง)
    @Column(unique = true, length = 255)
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

    /** V11: URL รูปโปรไฟล์ (Cloudinary, https) — null = ใช้ตัวอักษรแรกของ username แทน */
    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    /** V11: public_id ใน Cloudinary (ไว้ลบ/ทับรูปเดิม) */
    @Column(name = "avatar_public_id", length = 255)
    private String avatarPublicId;

    /** V9: key จาก pop-up ความชอบ เช่น ["spicy","noodle"] (ดู FoodPreference). null = ยังไม่เคยตั้ง */
    @Type(JsonType.class)
    @Column(name = "food_preferences", columnDefinition = "jsonb")
    private List<String> foodPreferences;

    /** V19: USER | ADMIN (ดู {@link Role}) — ตรวจจาก DB ทุกคำขอผ่าน UserAccessService ไม่เชื่อค่าใน JWT */
    @Column(nullable = false, length = 10)
    private String role = Role.USER.name();

    /** V19: ไม่ null = ถูกระงับ (login / refresh / access token ใช้ไม่ได้) */
    @Column(name = "suspended_at")
    private OffsetDateTime suspendedAt;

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
