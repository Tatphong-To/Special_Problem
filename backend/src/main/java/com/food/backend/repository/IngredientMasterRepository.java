package com.food.backend.repository;

import com.food.backend.domain.ingredient.IngredientMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IngredientMasterRepository extends JpaRepository<IngredientMaster, UUID> {
    Optional<IngredientMaster> findByName(String name);
}
