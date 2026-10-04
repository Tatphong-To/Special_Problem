package com.food.backend.repository;

import com.food.backend.domain.user.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** หลังรีเซ็ตรหัสผ่าน: ทุก session เดิมของ user ต้องล็อกอินใหม่ */
    @Modifying
    @Query("update RefreshToken t set t.revoked = true where t.user.id = :userId and t.revoked = false")
    int revokeAllForUser(@Param("userId") UUID userId);

    /** เปลี่ยนรหัสผ่าน: revoke ทุก session ยกเว้น session ปัจจุบัน (hash ของ refresh token ที่ส่งมา) */
    @Modifying
    @Query("update RefreshToken t set t.revoked = true where t.user.id = :userId and t.revoked = false"
            + " and t.tokenHash <> :keepHash")
    int revokeAllForUserExcept(@Param("userId") UUID userId, @Param("keepHash") String keepHash);
}
