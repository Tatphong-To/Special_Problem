package com.food.backend.repository;

import com.food.backend.domain.recipe.RecipeStep;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RecipeStepRepository extends JpaRepository<RecipeStep, UUID> {
    List<RecipeStep> findByRecipeMenuIdOrderByStepNumber(UUID menuId);
}
