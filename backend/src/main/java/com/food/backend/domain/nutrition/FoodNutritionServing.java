package com.food.backend.domain.nutrition;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** ตาราง `food_nutrition_serving` (Flyway V1) — โภชนาการต่อ 1 serving. UNIQUE (food_slug, serving_index). */
@Entity
@Table(name = "food_nutrition_serving")
@Getter
@Setter
@NoArgsConstructor
public class FoodNutritionServing {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "food_slug", nullable = false)
    private FoodItem foodItem;

    @Column(name = "serving_text", length = 150)
    private String servingText;

    @Column(name = "serving_value", precision = 10, scale = 3)
    private BigDecimal servingValue;

    @Column(name = "serving_index", nullable = false)
    private Integer servingIndex;

    @Column(name = "calories_kcal", precision = 8, scale = 2)
    private BigDecimal caloriesKcal;

    @Column(name = "fat_g", precision = 8, scale = 2)
    private BigDecimal fatG;

    @Column(name = "saturated_fat_g", precision = 8, scale = 2)
    private BigDecimal saturatedFatG;

    @Column(name = "polyunsaturated_fat_g", precision = 8, scale = 2)
    private BigDecimal polyunsaturatedFatG;

    @Column(name = "monounsaturated_fat_g", precision = 8, scale = 2)
    private BigDecimal monounsaturatedFatG;

    @Column(name = "trans_fat_g", precision = 8, scale = 2)
    private BigDecimal transFatG;

    @Column(name = "cholesterol_mg", precision = 8, scale = 2)
    private BigDecimal cholesterolMg;

    @Column(name = "sodium_mg", precision = 8, scale = 2)
    private BigDecimal sodiumMg;

    @Column(name = "potassium_mg", precision = 8, scale = 2)
    private BigDecimal potassiumMg;

    @Column(name = "carbohydrate_g", precision = 8, scale = 2)
    private BigDecimal carbohydrateG;

    @Column(name = "fiber_g", precision = 8, scale = 2)
    private BigDecimal fiberG;

    @Column(name = "sugar_g", precision = 8, scale = 2)
    private BigDecimal sugarG;

    @Column(name = "protein_g", precision = 8, scale = 2)
    private BigDecimal proteinG;

    @Column(name = "vitamin_a_dv", precision = 6, scale = 2)
    private BigDecimal vitaminADv;

    @Column(name = "vitamin_c_dv", precision = 6, scale = 2)
    private BigDecimal vitaminCDv;

    @Column(name = "calcium_dv", precision = 6, scale = 2)
    private BigDecimal calciumDv;

    @Column(name = "iron_dv", precision = 6, scale = 2)
    private BigDecimal ironDv;

    @Column(name = "vitamin_d_dv", precision = 6, scale = 2)
    private BigDecimal vitaminDDv;

    @Column(name = "vitamin_b6_dv", precision = 6, scale = 2)
    private BigDecimal vitaminB6Dv;

    @Column(name = "vitamin_b12_dv", precision = 6, scale = 2)
    private BigDecimal vitaminB12Dv;

    @Column(name = "magnesium_dv", precision = 6, scale = 2)
    private BigDecimal magnesiumDv;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "scrape_datetime")
    private OffsetDateTime scrapeDatetime;
}
