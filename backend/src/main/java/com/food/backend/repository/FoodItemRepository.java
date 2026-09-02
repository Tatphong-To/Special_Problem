package com.food.backend.repository;

import com.food.backend.domain.nutrition.FoodItem;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FoodItemRepository extends JpaRepository<FoodItem, String> {
}
