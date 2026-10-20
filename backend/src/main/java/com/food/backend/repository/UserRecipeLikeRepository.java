package com.food.backend.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.domain.recipe.UserRecipeLike;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface UserRecipeLikeRepository extends JpaRepository<UserRecipeLike, UUID> {

    /**
     * idempotent: กดถูกใจซ้ำไม่ error และไม่สร้างแถวซ้ำ (unique user_id, recipe_id) — บริบทของครั้งแรกคงไว้.
     * spinHistoryId / snapshot (JSON text) / source เป็น null ได้ (V10)
     */
    @Modifying
    @Query(value = "INSERT INTO user_recipe_likes (user_id, recipe_id, created_at, spin_history_id, preference_snapshot, source) "
            + "VALUES (:userId, :recipeId, :now, :spinHistoryId, CAST(:snapshot AS jsonb), :source) "
            + "ON CONFLICT (user_id, recipe_id) DO NOTHING", nativeQuery = true)
    int likeIfAbsent(@Param("userId") UUID userId, @Param("recipeId") UUID recipeId, @Param("now") OffsetDateTime now,
                     @Param("spinHistoryId") UUID spinHistoryId, @Param("snapshot") String snapshotJson,
                     @Param("source") String source);

    @Modifying
    @Query("delete from UserRecipeLike l where l.user.id = :userId and l.recipe.menuId = :recipeId")
    int unlike(@Param("userId") UUID userId, @Param("recipeId") UUID recipeId);

    @Query("select count(l) > 0 from UserRecipeLike l where l.user.id = :userId and l.recipe.menuId = :recipeId")
    boolean existsLike(@Param("userId") UUID userId, @Param("recipeId") UUID recipeId);

    @Query(value = "select l from UserRecipeLike l join fetch l.recipe where l.user.id = :userId",
            countQuery = "select count(l) from UserRecipeLike l where l.user.id = :userId")
    Page<UserRecipeLike> findPageByUser(@Param("userId") UUID userId, Pageable pageable);

    /** ข้อมูลที่ PreferenceProfileService ต้องใช้: tag ของเมนูที่ถูกใจ + เวลาที่กด */
    record LikedTags(UUID menuId, JsonNode tags, OffsetDateTime likedAt) {
        public LikedTags(JsonNode tags, OffsetDateTime likedAt) {
            this(null, tags, likedAt);
        }
    }

    @Query("select new com.food.backend.repository.UserRecipeLikeRepository$LikedTags(r.menuId, r.tags, l.createdAt) "
            + "from UserRecipeLike l join l.recipe r where l.user.id = :userId")
    List<LikedTags> findLikedTags(@Param("userId") UUID userId);

    long countByUserId(UUID userId);

    /** เมนูที่ถูกใจในช่วงเวลา [from, to) เรียงตามเวลาที่กด (หน้าวิเคราะห์: มื้อของวันนั้น) */
    @Query("select l from UserRecipeLike l join fetch l.recipe "
            + "where l.user.id = :userId and l.createdAt >= :from and l.createdAt < :to order by l.createdAt, l.id")
    List<UserRecipeLike> findByUserBetween(@Param("userId") UUID userId, @Param("from") OffsetDateTime from,
                                           @Param("to") OffsetDateTime to);

    /** เมนูที่ถูกใจของผู้ใช้คนนี้ (ของคนอื่น → ว่าง) */
    @Query("select l from UserRecipeLike l join fetch l.recipe where l.id = :id and l.user.id = :userId")
    java.util.Optional<UserRecipeLike> findOwn(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("select count(l) from UserRecipeLike l where l.user.id = :userId and l.createdAt >= :from and l.createdAt < :to")
    long countByUserBetween(@Param("userId") UUID userId, @Param("from") OffsetDateTime from,
                            @Param("to") OffsetDateTime to);
}
