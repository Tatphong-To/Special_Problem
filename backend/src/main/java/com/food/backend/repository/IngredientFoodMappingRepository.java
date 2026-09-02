package com.food.backend.repository;

import com.food.backend.domain.nutrition.IngredientFoodMapping;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IngredientFoodMappingRepository extends JpaRepository<IngredientFoodMapping, UUID> {
    List<IngredientFoodMapping> findByIngredientId(UUID ingredientId);
}
