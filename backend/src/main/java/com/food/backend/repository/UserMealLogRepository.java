package com.food.backend.repository;

import com.food.backend.domain.activity.UserMealLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserMealLogRepository extends JpaRepository<UserMealLog, UUID> {
    List<UserMealLog> findByUserIdOrderByConsumedDateDesc(UUID userId);
}
