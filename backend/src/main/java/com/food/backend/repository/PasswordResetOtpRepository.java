package com.food.backend.repository;

import com.food.backend.domain.auth.OtpPurpose;
import com.food.backend.domain.auth.PasswordResetOtp;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * ตาราง OTP ร่วมของทุก flow — ทุกคิวรีระบุ purpose เสมอ (V12) เพื่อไม่ให้ OTP / โควตาของ flow หนึ่งไปปนอีก flow:
 * กลุ่มรหัสผ่าน (PASSWORD_RESET + PASSWORD_CHANGE) ผูกด้วยอีเมลของบัญชี, EMAIL_CHANGE ผูกด้วยผู้ขอ + อีเมลปลายทาง.
 */
public interface PasswordResetOtpRepository extends JpaRepository<PasswordResetOtp, UUID> {

    /** กันขอรหัสพร้อมกันหลาย request ต่อ key เดียว (ล็อกถึงจบ transaction) */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext(:key))) l", nativeQuery = true)
    Integer lockEmail(@Param("key") String key);

    // ---- ต่ออีเมล (กลุ่มรหัสผ่าน: นับเฉพาะแถวของบัญชีจริง user not null; EMAIL_CHANGE: อีเมลปลายทาง) ----

    Optional<PasswordResetOtp> findFirstByEmailAndPurposeInAndUserIsNotNullOrderByCreatedAtDesc(
            String email, Collection<OtpPurpose> purposes);

    long countByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfter(
            String email, Collection<OtpPurpose> purposes, OffsetDateTime since);

    Optional<PasswordResetOtp> findFirstByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfterOrderByCreatedAtAsc(
            String email, Collection<OtpPurpose> purposes, OffsetDateTime since);

    /** รหัสล่าสุดที่ยังไม่ถูกใช้/แทนที่ — ล็อกแถวไว้กันเดารหัสคู่ขนานเกินจำนวนครั้ง */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PasswordResetOtp> findFirstByEmailAndPurposeInAndConsumedAtIsNullOrderByCreatedAtDesc(
            String email, Collection<OtpPurpose> purposes);

    @Modifying
    @Query("update PasswordResetOtp o set o.consumedAt = :now"
            + " where o.email = :email and o.purpose in :purposes and o.consumedAt is null")
    int consumeAllForEmail(@Param("email") String email, @Param("purposes") Collection<OtpPurpose> purposes,
                           @Param("now") OffsetDateTime now);

    // ---- ต่อผู้ใช้ ----

    Optional<PasswordResetOtp> findFirstByUser_IdAndPurposeOrderByCreatedAtDesc(UUID userId, OtpPurpose purpose);

    long countByUser_IdAndPurposeAndCreatedAtAfter(UUID userId, OtpPurpose purpose, OffsetDateTime since);

    Optional<PasswordResetOtp> findFirstByUser_IdAndPurposeAndCreatedAtAfterOrderByCreatedAtAsc(
            UUID userId, OtpPurpose purpose, OffsetDateTime since);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PasswordResetOtp> findFirstByUser_IdAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
            UUID userId, OtpPurpose purpose);

    @Modifying
    @Query("update PasswordResetOtp o set o.consumedAt = :now"
            + " where o.user.id = :userId and o.purpose in :purposes and o.consumedAt is null")
    int consumeAllForUser(@Param("userId") UUID userId, @Param("purposes") Collection<OtpPurpose> purposes,
                          @Param("now") OffsetDateTime now);
}
