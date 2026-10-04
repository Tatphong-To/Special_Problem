package com.food.backend.domain.auth;

import com.food.backend.domain.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** ตาราง `email_change_ticket` (V12) — ออกหลังยืนยันรหัสผ่านปัจจุบัน, ผูกกับ user, ใช้ได้ครั้งเดียว, เก็บ SHA-256. */
@Entity
@Table(name = "email_change_ticket")
@Getter
@Setter
@NoArgsConstructor
public class EmailChangeTicket {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    /** อีเมลที่ส่ง OTP ไปล่าสุด (lower-case) — null = ยังไม่ได้ส่ง */
    @Column(name = "new_email", length = 255)
    private String newEmail;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
