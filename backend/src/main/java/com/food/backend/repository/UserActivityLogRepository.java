package com.food.backend.repository;

import com.food.backend.domain.activity.UserActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserActivityLogRepository extends JpaRepository<UserActivityLog, UUID> {
    List<UserActivityLog> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
