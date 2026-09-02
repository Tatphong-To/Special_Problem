package com.food.backend.domain.recipe;

import com.food.backend.domain.ingredient.IngredientMaster;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * ตาราง `recipe_ingredient` (Flyway V1 + V2 position + V3 quantity_text).
 * UNIQUE (menu_id, ingredient_id, position) — วัตถุดิบเดียวกันปรากฏได้หลาย position ในสูตรเดียว.
 */
@Entity
@Table(name = "recipe_ingredient")
@Getter
@Setter
@NoArgsConstructor
public class RecipeIngredient {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "menu_id", nullable = false)
    private Recipe recipe;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ingredient_id", nullable = false)
    private IngredientMaster ingredient;

    @Column(precision = 8, scale = 2)
    private BigDecimal quantity;

    @Column(length = 30)
    private String unit;

    @Column(nullable = false)
    private Integer position = 1;

    @Column(name = "quantity_text", length = 200)
    private String quantityText;
}
