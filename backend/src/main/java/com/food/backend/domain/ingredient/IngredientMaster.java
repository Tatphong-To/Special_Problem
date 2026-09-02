package com.food.backend.domain.ingredient;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** ตาราง `ingredient_master` — วัตถุดิบแบบ canonical (Flyway V1). */
@Entity
@Table(name = "ingredient_master")
@Getter
@Setter
@NoArgsConstructor
public class IngredientMaster {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(nullable = false, unique = true, length = 150)
    private String name;

    @Column(length = 80)
    private String category;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;
}
