package com.food.backend.repository;

import com.food.backend.domain.product.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    List<Product> findByIngredientId(UUID ingredientId);

    /** รูป + ลิงก์ร้านค้าของวัตถุดิบ (หน้ารายละเอียดเมนู) */
    interface IngredientMedia {
        UUID getIngredientId();

        String getImageUrl();

        String getSourceUrl();
    }

    /**
     * 1 สินค้าต่อวัตถุดิบ: เฉพาะที่มีทั้งรูปและลิงก์ http(s), เลือกราคาถูกสุด (คงที่ด้วย product_id)
     */
    @Query(value = """
            SELECT DISTINCT ON (ingredient_id) ingredient_id AS ingredientId, image_url AS imageUrl, source_url AS sourceUrl
            FROM product
            WHERE ingredient_id IN (:ingredientIds)
              AND image_url IS NOT NULL AND image_url <> ''
              AND source_url ~* '^https?://'
            ORDER BY ingredient_id, price ASC NULLS LAST, product_id
            """, nativeQuery = true)
    List<IngredientMedia> findMediaForIngredients(@Param("ingredientIds") java.util.Collection<UUID> ingredientIds);

    String FILTER_WHERE = """
            WHERE ingredient_id = CAST(:ingredientId AS uuid)
              AND (CAST(:minPrice AS numeric) IS NULL OR price >= CAST(:minPrice AS numeric))
              AND (CAST(:maxPrice AS numeric) IS NULL OR price <= CAST(:maxPrice AS numeric))
            """;

    @Query(value = "SELECT * FROM product " + FILTER_WHERE,
            countQuery = "SELECT count(*) FROM product " + FILTER_WHERE,
            nativeQuery = true)
    Page<Product> browseByIngredient(@Param("ingredientId") UUID ingredientId,
                                     @Param("minPrice") BigDecimal minPrice,
                                     @Param("maxPrice") BigDecimal maxPrice,
                                     Pageable pageable);

    @Query(value = "SELECT category, count(*) FROM product WHERE category IS NOT NULL GROUP BY category",
            nativeQuery = true)
    List<Object[]> countByCategory();
}
