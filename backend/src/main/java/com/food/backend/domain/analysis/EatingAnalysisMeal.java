package com.food.backend.domain.analysis;

import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Type;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** ตาราง `eating_analysis_meal` (V14) — snapshot เมนูที่ใช้วิเคราะห์ (recipe_id null ได้ถ้าเมนูถูกลบภายหลัง) */
@Entity
@Table(name = "eating_analysis_meal")
@Getter
@Setter
@NoArgsConstructor
public class EatingAnalysisMeal {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "analysis_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID analysisId;

    @Column(name = "recipe_id", columnDefinition = "uuid")
    private UUID recipeId;

    @Column(name = "menu_name", columnDefinition = "text", nullable = false)
    private String menuName;

    @Column(name = "meal_slot", nullable = false, length = 20)
    private String mealSlot;

    @Column(name = "liked_at", nullable = false)
    private OffsetDateTime likedAt;

    @Type(JsonType.class)
    @Column(name = "food_groups", columnDefinition = "jsonb", nullable = false)
    private List<String> foodGroups;

    @Column(nullable = false)
    private Integer position;
}
