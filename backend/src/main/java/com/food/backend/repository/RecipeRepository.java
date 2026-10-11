package com.food.backend.repository;

import com.food.backend.domain.recipe.Recipe;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RecipeRepository extends JpaRepository<Recipe, UUID> {

    /**
     * ข้อมูลเบาๆ สำหรับรูปแบนเนอร์หน้าโหมดสุ่ม (จัดอันดับตามโปรไฟล์ความชอบ).
     * imageUrl = recipe.image_url เดิม (ใช้คัดเมนูเท่านั้น), cdnImageUrl = รูปของเราที่ส่งให้หน้าเว็บ (ไม่มี → null)
     */
    record BannerCandidate(UUID id, String name, String imageUrl, com.fasterxml.jackson.databind.JsonNode tags,
                           String cdnImageUrl) {
    }

    @Query("select new com.food.backend.repository.RecipeRepository$BannerCandidate(r.menuId, r.menuName, r.imageUrl, r.tags, r.cdnImageUrl) "
            + "from Recipe r where r.imageUrl is not null and r.imageUrl <> ''")
    List<BannerCandidate> findBannerCandidates();

    String BROWSE_WHERE = """
            WHERE (CAST(:search AS text) IS NULL OR menu_name ILIKE '%' || CAST(:search AS text) || '%')
              AND (CAST(:tagsJson AS text) IS NULL
                   OR CASE WHEN CAST(:tagsAny AS boolean)
                           THEN EXISTS (SELECT 1 FROM jsonb_array_elements_text(recipe.tags) e
                                        WHERE e = ANY(CAST(:tagsArr AS text[])))
                           ELSE recipe.tags @> CAST(:tagsJson AS jsonb) END)
              AND (CAST(:excluded AS text) IS NULL OR menu_id <> ALL(CAST(CAST(:excluded AS text) AS uuid[])))
            """;

    @Query(value = "SELECT * FROM recipe " + BROWSE_WHERE,
            countQuery = "SELECT count(*) FROM recipe " + BROWSE_WHERE,
            nativeQuery = true)
    Page<Recipe> browse(@Param("search") String search,
                        @Param("tagsJson") String tagsJson,
                        @Param("tagsArr") String tagsArr,
                        @Param("tagsAny") Boolean tagsAny,
                        @Param("excluded") String excluded,
                        Pageable pageable);

    @Query(value = """
            SELECT DISTINCT jsonb_array_elements_text(tags) AS t
            FROM recipe WHERE tags IS NOT NULL ORDER BY t
            """, nativeQuery = true)
    List<String> findDistinctTags();
}
