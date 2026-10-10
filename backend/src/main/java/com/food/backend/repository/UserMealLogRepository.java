package com.food.backend.repository;

import com.food.backend.domain.activity.UserMealLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserMealLogRepository extends JpaRepository<UserMealLog, UUID> {
    List<UserMealLog> findByUserIdOrderByConsumedDateDesc(UUID userId);

    Optional<UserMealLog> findByIdAndUserId(UUID id, UUID userId);

    Optional<UserMealLog> findByLikeId(UUID likeId);

    List<UserMealLog> findByLikeIdIn(Collection<UUID> likeIds);

    @Query("""
            SELECT m FROM UserMealLog m WHERE m.userId = :userId AND m.consumedDate = :date AND m.source = 'MANUAL'
            ORDER BY m.consumedAt, m.id""")
    List<UserMealLog> findManual(@Param("userId") UUID userId, @Param("date") LocalDate date);
}
