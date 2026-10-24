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

    /**
     * ชื่อสั้น / tag ที่แอดมินทับ (recipe_override) ชนะค่าต้นทาง — ค้นหาเจอทั้งชื่อบทความและชื่อสั้นที่แอดมินตั้ง;
     * excludeTagsArr = ตัดเมนูที่มี tag ใด tag หนึ่งในรายการ (แท็บ "เมนูอาหารไทย" ตัดเมนูที่มี tag อาหารต่างชาติ)
     */
    String BROWSE_WHERE = """
            WHERE (CAST(:search AS text) IS NULL OR menu_name ILIKE '%' || CAST(:search AS text) || '%'
                   OR EXISTS (SELECT 1 FROM recipe_override o WHERE o.menu_id = recipe.menu_id
                              AND o.short_name ILIKE '%' || CAST(:search AS text) || '%'))
              AND (CAST(:tagsJson AS text) IS NULL
                   OR CASE WHEN CAST(:tagsAny AS boolean)
                           THEN EXISTS (SELECT 1 FROM jsonb_array_elements_text(
                                          coalesce((SELECT o.tags FROM recipe_override o WHERE o.menu_id = recipe.menu_id),
                                                   recipe.tags)) e
                                        WHERE e = ANY(CAST(:tagsArr AS text[])))
                           ELSE coalesce((SELECT o.tags FROM recipe_override o WHERE o.menu_id = recipe.menu_id), recipe.tags)
                                @> CAST(:tagsJson AS jsonb) END)
              AND (CAST(:excluded AS text) IS NULL OR menu_id <> ALL(CAST(CAST(:excluded AS text) AS uuid[])))
              AND (CAST(:excludeTagsArr AS text) IS NULL
                   OR NOT EXISTS (SELECT 1 FROM jsonb_array_elements_text(
                                    coalesce((SELECT o.tags FROM recipe_override o WHERE o.menu_id = recipe.menu_id),
                                             recipe.tags)) e
                                  WHERE e = ANY(CAST(:excludeTagsArr AS text[]))))
            """;

    @Query(value = "SELECT * FROM recipe " + BROWSE_WHERE,
            countQuery = "SELECT count(*) FROM recipe " + BROWSE_WHERE,
            nativeQuery = true)
    Page<Recipe> browse(@Param("search") String search,
                        @Param("tagsJson") String tagsJson,
                        @Param("tagsArr") String tagsArr,
                        @Param("tagsAny") Boolean tagsAny,
                        @Param("excluded") String excluded,
                        @Param("excludeTagsArr") String excludeTagsArr,
                        Pageable pageable);

    @Query(value = """
            SELECT DISTINCT jsonb_array_elements_text(coalesce(o.tags, r.tags)) AS t
            FROM recipe r LEFT JOIN recipe_override o ON o.menu_id = r.menu_id
            WHERE coalesce(o.tags, r.tags) IS NOT NULL ORDER BY t
            """, nativeQuery = true)
    List<String> findDistinctTags();
}
