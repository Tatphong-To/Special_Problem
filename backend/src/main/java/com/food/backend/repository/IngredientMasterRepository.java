package com.food.backend.repository;

import com.food.backend.domain.ingredient.IngredientMaster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IngredientMasterRepository extends JpaRepository<IngredientMaster, UUID> {

    Optional<IngredientMaster> findByName(String name);

    String BROWSE_WHERE = """
            WHERE (CAST(:search AS text) IS NULL OR name ILIKE '%' || CAST(:search AS text) || '%')
              AND (CAST(:category AS text) IS NULL OR category = CAST(:category AS text))
            """;

    @Query(value = "SELECT * FROM ingredient_master " + BROWSE_WHERE,
            countQuery = "SELECT count(*) FROM ingredient_master " + BROWSE_WHERE,
            nativeQuery = true)
    Page<IngredientMaster> browse(@Param("search") String search,
                                  @Param("category") String category,
                                  Pageable pageable);

    @Query(value = "SELECT category, count(*) FROM ingredient_master WHERE category IS NOT NULL GROUP BY category",
            nativeQuery = true)
    List<Object[]> countByCategory();
}
