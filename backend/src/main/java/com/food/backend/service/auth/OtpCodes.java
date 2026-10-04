package com.food.backend.service.auth;

import com.food.backend.config.PasswordResetProperties;
import com.food.backend.domain.auth.OtpPurpose;
import com.food.backend.domain.auth.PasswordResetOtp;
import com.food.backend.domain.user.User;
import com.food.backend.exception.OtpVerificationException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.PasswordResetOtpRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * กฎ OTP 6 หลักที่เดียวของระบบ (ลืมรหัสผ่าน / เปลี่ยนรหัสผ่าน / เปลี่ยนอีเมล): cooldown, โควตาต่อชั่วโมง,
 * สร้างรหัส (เก็บ BCrypt), ตรวจรหัส (หมดอายุ / ผิดได้ otpMaxAttempts ครั้ง / ใช้ได้ครั้งเดียว) + ข้อความ error.
 * ผู้เรียกเลือกเองว่าจะนับโควตาด้วย key ไหน (อีเมล / ผู้ใช้) — ค่าตั้งอยู่ที่ app.password-reset.*
 */
@Component
public class OtpCodes {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PasswordResetOtpRepository otps;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetProperties props;

    public OtpCodes(PasswordResetOtpRepository otps, PasswordEncoder passwordEncoder, PasswordResetProperties props) {
        this.otps = otps;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
    }

    public long ttlSeconds() {
        return props.otpTtl();
    }

    public long ttlMinutes() {
        return Math.max(1, props.otpTtl() / 60);
    }

    public long cooldownSeconds() {
        return props.resendCooldown();
    }

    /** @param last รหัสล่าสุดของ key นี้ — ยังไม่พ้น cooldown → 429 OTP_COOLDOWN */
    public void checkCooldown(Optional<PasswordResetOtp> last, OffsetDateTime now) {
        if (last.isEmpty()) return;
        long elapsed = Duration.between(last.get().getCreatedAt(), now).toSeconds();
        if (elapsed < props.resendCooldown()) {
            long wait = props.resendCooldown() - elapsed;
            throw new TooManyRequestsException(TooManyRequestsException.OTP_COOLDOWN,
                    "กรุณารอ " + wait + " วินาที ก่อนขอรหัสใหม่อีกครั้ง", wait);
        }
    }

    /** @param countInHour จำนวนครั้งใน 1 ชม. ล่าสุด, oldestInHour ครั้งแรกในช่วงนั้น — ครบโควตา → 429 OTP_HOURLY_LIMIT */
    public void checkHourly(long countInHour, Optional<PasswordResetOtp> oldestInHour, OffsetDateTime now) {
        if (countInHour < props.maxRequestsPerHour()) return;
        long wait = oldestInHour.map(o -> Duration.between(now, o.getCreatedAt().plusHours(1)).toSeconds()).orElse(3600L);
        throw new TooManyRequestsException(TooManyRequestsException.OTP_HOURLY_LIMIT,
                "ขอรหัสยืนยันเกินจำนวนครั้งที่กำหนด กรุณาลองใหม่ในอีก " + Math.max(1, wait / 60) + " นาที", wait);
    }

    /** สร้างแถว OTP ใหม่ แล้วคืนรหัสดิบ (ให้ผู้เรียกส่งเมล — ห้าม log) */
    public String issue(String email, User user, OtpPurpose purpose, OffsetDateTime now) {
        String otp = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        PasswordResetOtp row = new PasswordResetOtp();
        row.setEmail(email);
        row.setUser(user);
        row.setPurpose(purpose);
        row.setOtpHash(passwordEncoder.encode(otp));
        row.setExpiresAt(now.plusSeconds(props.otpTtl()));
        row.setAttempts(0);
        row.setCreatedAt(now);
        otps.saveAndFlush(row);
        return otp;
    }

    /**
     * ตรวจรหัสกับแถวล่าสุดที่ยังใช้ได้ — ผ่านแล้วแถวถูกใช้ (consumed) ทันที. ไม่ผ่าน → OtpVerificationException
     * (ผู้เรียกต้องใช้ {@code noRollbackFor} เพื่อให้การนับครั้งที่ผิด commit).
     *
     * @param ownerOk false = แถวนี้ไม่ใช่ของผู้ขอ → ถือว่ารหัสผิด
     */
    public void verify(Optional<PasswordResetOtp> latest, String otp, boolean ownerOk, OffsetDateTime now) {
        PasswordResetOtp row = latest.orElseThrow(() -> new OtpVerificationException("OTP_NOT_FOUND",
                "ไม่พบรหัสยืนยันที่ใช้งานได้ กรุณากด \"ส่งรหัสอีกครั้ง\""));
        if (row.getExpiresAt().isBefore(now)) {
            row.setConsumedAt(now);
            throw new OtpVerificationException("OTP_EXPIRED", "รหัสยืนยันหมดอายุแล้ว กรุณาขอรหัสใหม่");
        }
        if (row.getAttempts() >= props.otpMaxAttempts()) {
            throw tooManyAttempts();
        }
        // แถวเก่าที่ user = null (ก่อนเปลี่ยนมาตอบ 404) ถือว่าผิดเสมอ
        boolean ok = ownerOk && row.getUser() != null && passwordEncoder.matches(otp, row.getOtpHash());
        if (!ok) {
            row.setAttempts(row.getAttempts() + 1);
            int left = props.otpMaxAttempts() - row.getAttempts();
            if (left <= 0) {
                row.setConsumedAt(now);
                throw tooManyAttempts();
            }
            throw new OtpVerificationException("OTP_INVALID", "รหัสยืนยันไม่ถูกต้อง (ใส่ได้อีก " + left + " ครั้ง)");
        }
        row.setConsumedAt(now); // ใช้ได้ครั้งเดียว
    }

    private OtpVerificationException tooManyAttempts() {
        return new OtpVerificationException("OTP_TOO_MANY_ATTEMPTS",
                "ใส่รหัสผิดเกิน " + props.otpMaxAttempts() + " ครั้ง กรุณาขอรหัสใหม่");
    }
}
