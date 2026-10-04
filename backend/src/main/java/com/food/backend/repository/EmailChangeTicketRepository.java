package com.food.backend.repository;

import com.food.backend.domain.auth.EmailChangeTicket;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface EmailChangeTicketRepository extends JpaRepository<EmailChangeTicket, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<EmailChangeTicket> findByTokenHash(String tokenHash);

    /** ยืนยันรหัสผ่านใหม่ = ticket เก่าของผู้ใช้ใช้ไม่ได้แล้ว */
    @Modifying
    @Query("update EmailChangeTicket t set t.usedAt = :now where t.user.id = :userId and t.usedAt is null")
    int useAllForUser(@Param("userId") UUID userId, @Param("now") OffsetDateTime now);
}
