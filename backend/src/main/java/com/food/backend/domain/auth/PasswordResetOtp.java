package com.food.backend.domain.auth;

import com.food.backend.domain.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ตาราง `password_reset_otp` (V7, + purpose V12) — 1 แถวต่อการขอรหัส 1 ครั้ง. user = null = แถวเก่าก่อนตอบ 404.
 * EMAIL_CHANGE: email = อีเมลปลายทางที่จะเปลี่ยนไป, user = ผู้ขอ.
 */
@Entity
@Table(name = "password_reset_otp")
@Getter
@Setter
@NoArgsConstructor
public class PasswordResetOtp {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(nullable = false, length = 255)
    private String email;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "otp_hash", nullable = false, length = 255)
    private String otpHash;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** V12: flow ที่ขอรหัสนี้ — นับโควตาแยกกลุ่ม (ดู OtpPurpose) */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OtpPurpose purpose = OtpPurpose.PASSWORD_RESET;
}
