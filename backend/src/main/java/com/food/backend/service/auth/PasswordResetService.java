package com.food.backend.service.auth;

import com.food.backend.api.auth.dto.ForgotPasswordResponse;
import com.food.backend.api.auth.dto.ResetPasswordRequest;
import com.food.backend.api.auth.dto.VerifyOtpResponse;
import com.food.backend.config.PasswordResetProperties;
import com.food.backend.domain.auth.OtpPurpose;
import com.food.backend.domain.auth.PasswordResetOtp;
import com.food.backend.domain.auth.PasswordResetToken;
import com.food.backend.domain.user.User;
import com.food.backend.exception.EmailNotFoundException;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.exception.OtpVerificationException;
import com.food.backend.exception.ResetTokenInvalidException;
import com.food.backend.exception.SamePasswordException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.PasswordResetOtpRepository;
import com.food.backend.repository.PasswordResetTokenRepository;
import com.food.backend.repository.RefreshTokenRepository;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.mail.OtpMailService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * ลืมรหัสผ่าน: forgot (ส่ง OTP) → verify (OTP → reset token) → reset (ตั้งรหัสใหม่).
 * เปลี่ยนรหัสผ่านจากหน้าโปรไฟล์ (login อยู่) ใช้ขั้นตอน/ตาราง/โควตาเดียวกัน ผ่านเมธอด *ForUser
 * — อีเมลมาจากบัญชีใน token เท่านั้น, reset token ต้องเป็นของผู้ใช้คนนั้น, สำเร็จแล้ว revoke เฉพาะ session อื่น.
 *
 * <ul>
 *   <li>OTP เก็บเป็น BCrypt, reset token เก็บเป็น SHA-256 — ไม่มีค่าดิบใน DB/log</li>
 *   <li>อีเมลที่ไม่มีในระบบ → 404 (เจ้าของโปรเจกต์เลือกให้แจ้งผู้ใช้ชัดเจน) ไม่สร้างแถว/ไม่ส่งเมล/ไม่นับ cooldown;
 *       กันไล่เดาอีเมลด้วย rate limit ต่อ IP ({@link IpRateLimiter})</li>
 *   <li>ส่งเมลแบบรอผลภายใน transaction: ส่งไม่ผ่าน → rollback (OTP ใหม่หาย, รหัสเก่ายังใช้ได้, ไม่ติด cooldown) → 503</li>
 *   <li>ขอรหัสใหม่ = รหัสเก่าของอีเมลนั้นใช้ไม่ได้ทันที; ใส่ผิดครบ otpMaxAttempts ต้องขอใหม่</li>
 * </ul>
 */
@Service
public class PasswordResetService {

    public static final String NO_EMAIL = "กรุณาเพิ่มอีเมลในข้อมูลส่วนตัวก่อนเปลี่ยนรหัสผ่าน";
    static final String SENT_MESSAGE = "ส่งรหัสยืนยัน 6 หลักไปที่อีเมลของท่านแล้ว กรุณาตรวจสอบกล่องจดหมาย";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final PasswordResetOtpRepository otps;
    private final PasswordResetTokenRepository resetTokens;
    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final OtpMailService mailService;
    private final IpRateLimiter ipRateLimiter;
    private final PasswordResetProperties props;
    private final OtpCodes otpCodes;

    public PasswordResetService(PasswordResetOtpRepository otps, PasswordResetTokenRepository resetTokens,
                                RefreshTokenRepository refreshTokens, UserRepository users,
                                PasswordEncoder passwordEncoder, OtpMailService mailService,
                                IpRateLimiter ipRateLimiter, PasswordResetProperties props, OtpCodes otpCodes) {
        this.otps = otps;
        this.resetTokens = resetTokens;
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.ipRateLimiter = ipRateLimiter;
        this.props = props;
        this.otpCodes = otpCodes;
    }

    /**
     * @param clientIp ใช้นับ rate limit ต่อ IP (นับก่อนค้นอีเมล — ทุกครั้งที่ยิง ไม่ว่าอีเมลมีหรือไม่)
     */
    @Transactional
    public ForgotPasswordResponse requestOtp(String rawEmail, String clientIp) {
        long ipWait = ipRateLimiter.tryAcquire(clientIp);
        if (ipWait > 0) {
            throw new TooManyRequestsException(TooManyRequestsException.IP_RATE_LIMITED,
                    "ลองใหม่อีกครั้งในอีกสักครู่", ipWait);
        }

        String email = normalize(rawEmail);
        User user = users.findFirstByEmailIgnoreCase(email).orElseThrow(EmailNotFoundException::new);
        return issueOtp(user, email, OtpPurpose.PASSWORD_RESET);
    }

    /**
     * เปลี่ยนรหัสผ่านจากหน้าโปรไฟล์: ส่ง OTP ไปที่อีเมลของบัญชีนี้เท่านั้น (ไม่รับอีเมลจาก request).
     * cooldown / โควตาต่อชั่วโมงนับร่วมกับ forgot-password (แถวเดียวกันในตาราง ผูกด้วยอีเมล).
     */
    @Transactional
    public ForgotPasswordResponse requestOtpForUser(UUID userId) {
        User user = loadUser(userId);
        return issueOtp(user, emailOf(user), OtpPurpose.PASSWORD_CHANGE);
    }

    private ForgotPasswordResponse issueOtp(User user, String email, OtpPurpose purpose) {
        otps.lockEmail(email); // request พร้อมกันของอีเมลเดียวกันต่อคิวกัน → cooldown นับถูก
        OffsetDateTime now = OffsetDateTime.now();
        List<OtpPurpose> group = OtpPurpose.PASSWORD_GROUP; // ลืมรหัส + เปลี่ยนรหัส นับร่วมกันต่ออีเมล

        // นับเฉพาะแถวของบัญชีจริง (แถว user = null เป็นของเก่าก่อนเปลี่ยนมาตอบ 404)
        otpCodes.checkCooldown(otps.findFirstByEmailAndPurposeInAndUserIsNotNullOrderByCreatedAtDesc(email, group), now);
        OffsetDateTime hourAgo = now.minusHours(1);
        otpCodes.checkHourly(otps.countByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfter(email, group, hourAgo),
                otps.findFirstByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfterOrderByCreatedAtAsc(email, group, hourAgo),
                now);

        otps.consumeAllForEmail(email, group, now); // รหัสเก่าใช้ไม่ได้แล้ว (rollback กลับถ้าส่งเมลไม่ผ่าน)
        String otp = otpCodes.issue(email, user, purpose, now);

        // รอผลการส่ง: ล้มเหลว → MailDeliveryFailedException (RuntimeException) → rollback ทั้ง transaction → 503
        mailService.sendOtp(user.getEmail(), otp, otpCodes.ttlMinutes(), purpose);
        return new ForgotPasswordResponse(SENT_MESSAGE, otpCodes.cooldownSeconds(), otpCodes.ttlSeconds());
    }

    /** noRollbackFor: นับครั้งที่ใส่ผิดต้อง commit แม้จะตอบ error */
    @Transactional(noRollbackFor = OtpVerificationException.class)
    public VerifyOtpResponse verifyOtp(String rawEmail, String otp) {
        return verify(normalize(rawEmail), otp, null);
    }

    /** หน้าโปรไฟล์: ตรวจ OTP ของอีเมลบัญชีนี้ — OTP ต้องออกให้ผู้ใช้คนนี้ (กันกรณีอีเมลเคยเป็นของบัญชีอื่น) */
    @Transactional(noRollbackFor = OtpVerificationException.class)
    public VerifyOtpResponse verifyOtpForUser(UUID userId, String otp) {
        User user = loadUser(userId);
        return verify(emailOf(user), otp, userId);
    }

    /** @param ownerId null = forgot-password (ใครก็ได้ที่ถือ OTP ของอีเมลนั้น), ไม่ null = ต้องเป็น OTP ของผู้ใช้คนนี้ */
    private VerifyOtpResponse verify(String email, String otp, UUID ownerId) {
        OffsetDateTime now = OffsetDateTime.now();
        Optional<PasswordResetOtp> latest =
                otps.findFirstByEmailAndPurposeInAndConsumedAtIsNullOrderByCreatedAtDesc(email, OtpPurpose.PASSWORD_GROUP);
        boolean ownerOk = ownerId == null
                || latest.map(r -> r.getUser() != null && ownerId.equals(r.getUser().getId())).orElse(false);
        otpCodes.verify(latest, otp, ownerOk, now);

        PasswordResetOtp row = latest.get();
        String rawToken = randomToken();
        PasswordResetToken token = new PasswordResetToken();
        token.setUser(row.getUser());
        token.setTokenHash(TokenHashing.sha256(rawToken));
        token.setExpiresAt(now.plusSeconds(props.resetTokenTtl()));
        token.setCreatedAt(now);
        resetTokens.save(token);
        return new VerifyOtpResponse(rawToken, props.resetTokenTtl());
    }

    /** forgot-password: ตั้งรหัสใหม่แล้ว session เดิมทุกเครื่องต้องล็อกอินใหม่ */
    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        User user = applyNewPassword(req.resetToken(), req.newPassword(), null);
        refreshTokens.revokeAllForUser(user.getId());
    }

    /**
     * หน้าโปรไฟล์: reset token ต้องเป็นของผู้ใช้ที่ login อยู่; สำเร็จแล้ว revoke ทุก session ยกเว้น
     * refresh token ที่ส่งมา (session ปัจจุบันใช้งานต่อได้).
     */
    @Transactional
    public void resetPasswordForUser(UUID userId, String rawResetToken, String newPassword, String keepRefreshToken) {
        applyNewPassword(rawResetToken, newPassword, userId);
        String keep = keepRefreshToken == null || keepRefreshToken.isBlank() ? "" : TokenHashing.sha256(keepRefreshToken);
        refreshTokens.revokeAllForUserExcept(userId, keep);
    }

    private User applyNewPassword(String rawResetToken, String newPassword, UUID ownerId) {
        OffsetDateTime now = OffsetDateTime.now();
        PasswordResetToken token = resetTokens.findByTokenHash(TokenHashing.sha256(rawResetToken))
                .orElseThrow(ResetTokenInvalidException::new);
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(now)
                || (ownerId != null && !ownerId.equals(token.getUser().getId()))) {
            throw new ResetTokenInvalidException();
        }
        User user = token.getUser();
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new SamePasswordException(); // token ยังใช้ต่อได้ — ให้ลองรหัสอื่น
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        resetTokens.useAllForUser(user.getId(), now);
        otps.consumeAllForUser(user.getId(), OtpPurpose.PASSWORD_GROUP, now);
        return user;
    }

    private User loadUser(UUID userId) {
        return users.findById(userId).orElseThrow(InvalidCredentialsException::new);
    }

    /** อีเมลของบัญชี (normalize) — ยังไม่มีอีเมล → 400 ที่ช่อง email */
    private static String emailOf(User user) {
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new FieldValidationException("email", NO_EMAIL);
        }
        return normalize(user.getEmail());
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String randomToken() {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        return URL_ENCODER.encodeToString(raw);
    }
}
