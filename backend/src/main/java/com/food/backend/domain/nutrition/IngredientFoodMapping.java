package com.food.backend.domain.nutrition;

import com.food.backend.domain.ingredient.IngredientMaster;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * ตาราง `ingredient_food_mapping` (Flyway V1) — จับคู่ ingredient_master ↔ food_item
 * แบบ fuzzy/manual. UNIQUE (ingredient_id, food_slug). ยังว่าง (Phase 2.3 parked → 8.1a).
 */
@Entity
@Table(name = "ingredient_food_mapping")
@Getter
@Setter
@NoArgsConstructor
public class IngredientFoodMapping {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ingredient_id", nullable = false)
    private IngredientMaster ingredient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "food_slug", nullable = false)
    private FoodItem foodItem;

    @Column(name = "serving_index")
    private Integer servingIndex;

    @Column(name = "match_confidence", precision = 4, scale = 3)
    private BigDecimal matchConfidence;

    @Column(nullable = false)
    private boolean verified = false;
}
