package com.food.backend.domain.nutrition;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/** ตาราง `food_item` (Flyway V1) — หัวอาหาร 1 รายการ (PK = food_slug จาก source). */
@Entity
@Table(name = "food_item")
@Getter
@Setter
@NoArgsConstructor
public class FoodItem {

    @Id
    @Column(name = "food_slug", length = 255, nullable = false)
    private String foodSlug;

    @Column(name = "food_name_en", length = 255)
    private String foodNameEn;

    @Column(name = "food_name_th", length = 255)
    private String foodNameTh;

    @Column(name = "food_url", length = 500)
    private String foodUrl;

    @Column(length = 50)
    private String source;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;
}
