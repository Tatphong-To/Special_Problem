package com.food.backend.repository;

import com.food.backend.domain.nutrition.FoodNutritionServing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FoodNutritionServingRepository extends JpaRepository<FoodNutritionServing, UUID> {
    List<FoodNutritionServing> findByFoodItemFoodSlugOrderByServingIndex(String foodSlug);
}
