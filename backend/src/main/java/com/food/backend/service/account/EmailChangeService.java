package com.food.backend.service.account;

import com.food.backend.api.account.dto.AccountResponse;
import com.food.backend.api.account.dto.EmailChangeDtos.TicketResponse;
import com.food.backend.api.auth.dto.ForgotPasswordResponse;
import com.food.backend.config.AccountProperties;
import com.food.backend.domain.auth.EmailChangeTicket;
import com.food.backend.domain.auth.OtpPurpose;
import com.food.backend.domain.auth.PasswordResetOtp;
import com.food.backend.domain.user.User;
import com.food.backend.exception.DuplicateAccountException;
import com.food.backend.exception.EmailTicketInvalidException;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.exception.OtpVerificationException;
import com.food.backend.exception.TooManyRequestsException;
import com.food.backend.repository.EmailChangeTicketRepository;
import com.food.backend.repository.PasswordResetOtpRepository;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.auth.OtpCodes;
import com.food.backend.service.auth.TokenHashing;
import com.food.backend.service.mail.AccountMailService;
import com.food.backend.service.mail.OtpMailService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * เปลี่ยน / เพิ่มอีเมลจากหน้าโปรไฟล์ — ยืนยัน 2 ชั้น:
 * <ol>
 *   <li>ยืนยันรหัสผ่านปัจจุบัน → ticket (SHA-256 ใน DB, อายุ app.account.email-change-ticket-ttl, ผูกผู้ใช้, ใช้ครั้งเดียว)
 *       ผิด → 400 currentPassword, ผิดครบ → 429 ({@link PasswordAttemptLimiter})</li>
 *   <li>ticket + อีเมลใหม่ → OTP 6 หลักไปที่อีเมลใหม่ (กฎ OTP เดียวกับลืมรหัสผ่าน ผ่าน {@link OtpCodes};
 *       cooldown ต่อผู้ใช้, โควตาต่อชั่วโมงต่อผู้ใช้และต่ออีเมลปลายทาง — purpose EMAIL_CHANGE แยกจากกลุ่มรหัสผ่าน)</li>
 *   <li>ticket + OTP → เปลี่ยนอีเมล (ตรวจซ้ำว่าไม่ถูกชิง, unique index เดิม), ยกเลิก OTP ลืมรหัสผ่านของอีเมลเดิม,
 *       แจ้งอีเมลเดิมหลัง commit (ส่งไม่ได้แค่ log)</li>
 * </ol>
 * ห้าม log รหัสผ่าน / ticket / OTP.
 */
@Service
public class EmailChangeService {

    public static final String WRONG_PASSWORD = "รหัสผ่านไม่ถูกต้อง";
    public static final String TOO_MANY_ATTEMPTS = "ลองใหม่อีกครั้งในอีกสักครู่";
    public static final String PASSWORD_ATTEMPTS = "PASSWORD_ATTEMPTS_EXCEEDED";
    public static final String SAME_EMAIL = "อีเมลนี้เป็นอีเมลปัจจุบันของคุณอยู่แล้ว";
    static final String SENT_MESSAGE = "ส่งรหัสยืนยัน 6 หลักไปที่อีเมลใหม่แล้ว กรุณาตรวจสอบกล่องจดหมาย";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final List<OtpPurpose> EMAIL_CHANGE = List.of(OtpPurpose.EMAIL_CHANGE);

    private final UserRepository users;
    private final EmailChangeTicketRepository tickets;
    private final PasswordResetOtpRepository otps;
    private final OtpCodes otpCodes;
    private final PasswordEncoder passwordEncoder;
    private final PasswordAttemptLimiter attempts;
    private final OtpMailService otpMail;
    private final AccountMailService accountMail;
    private final AccountProperties props;

    private final com.food.backend.service.analysis.AnalysisRules rules;

    public EmailChangeService(UserRepository users, EmailChangeTicketRepository tickets, PasswordResetOtpRepository otps,
                              OtpCodes otpCodes, PasswordEncoder passwordEncoder, PasswordAttemptLimiter attempts,
                              OtpMailService otpMail, AccountMailService accountMail, AccountProperties props,
                              com.food.backend.service.analysis.AnalysisRules rules) {
        this.rules = rules;
        this.users = users;
        this.tickets = tickets;
        this.otps = otps;
        this.otpCodes = otpCodes;
        this.passwordEncoder = passwordEncoder;
        this.attempts = attempts;
        this.otpMail = otpMail;
        this.accountMail = accountMail;
        this.props = props;
    }

    /** ขั้นที่ 0: รหัสผ่านถูก → ticket ใหม่ (ticket เก่าของผู้ใช้ใช้ไม่ได้แล้ว) */
    @Transactional
    public TicketResponse verifyPassword(UUID userId, String currentPassword) {
        User user = load(userId);
        long wait = attempts.retryAfterSeconds(userId);
        if (wait > 0) {
            throw new TooManyRequestsException(PASSWORD_ATTEMPTS, TOO_MANY_ATTEMPTS, wait);
        }
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            attempts.recordFailure(userId);
            // ผิดครั้งที่ครบเกณฑ์ → แจ้งว่าถูกจำกัดทันที (ไม่ใช่ "รหัสผ่านไม่ถูกต้อง" อีกครั้งแล้วค่อยเจอ 429 ตอนลองครั้งถัดไป)
            long locked = attempts.retryAfterSeconds(userId);
            if (locked > 0) {
                throw new TooManyRequestsException(PASSWORD_ATTEMPTS, TOO_MANY_ATTEMPTS, locked);
            }
            throw new FieldValidationException("currentPassword", WRONG_PASSWORD);
        }
        attempts.reset(userId);

        OffsetDateTime now = OffsetDateTime.now();
        tickets.useAllForUser(userId, now);
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String rawTicket = URL_ENCODER.encodeToString(raw);
        EmailChangeTicket ticket = new EmailChangeTicket();
        ticket.setUser(user);
        ticket.setTokenHash(TokenHashing.sha256(rawTicket));
        ticket.setExpiresAt(now.plusSeconds(props.emailChangeTicketTtl()));
        ticket.setCreatedAt(now);
        tickets.save(ticket);
        return new TicketResponse(rawTicket, props.emailChangeTicketTtl());
    }

    /** ขั้นที่ 1: ส่ง OTP ไปที่อีเมลใหม่ ({@code newEmail} trim + lower-case แล้วใน DTO) */
    @Transactional
    public ForgotPasswordResponse sendOtp(UUID userId, String rawTicket, String newEmail) {
        OffsetDateTime now = OffsetDateTime.now();
        EmailChangeTicket ticket = requireTicket(userId, rawTicket, now);
        User user = ticket.getUser();
        if (user.getEmail() != null && user.getEmail().equalsIgnoreCase(newEmail)) {
            throw new FieldValidationException("newEmail", SAME_EMAIL);
        }
        if (users.existsByEmailIgnoreCaseAndIdNot(newEmail, userId)) {
            throw new DuplicateAccountException(Map.of("newEmail", DuplicateAccountException.EMAIL_TAKEN));
        }

        // คำขอพร้อมกันของผู้ใช้เดียวกัน / อีเมลปลายทางเดียวกันต่อคิวกัน → cooldown / โควตานับถูก
        otps.lockEmail("email-change:user:" + userId);
        otps.lockEmail("email-change:to:" + newEmail);
        otpCodes.checkCooldown(otps.findFirstByUser_IdAndPurposeOrderByCreatedAtDesc(userId, OtpPurpose.EMAIL_CHANGE), now);
        OffsetDateTime hourAgo = now.minusHours(1);
        otpCodes.checkHourly(otps.countByUser_IdAndPurposeAndCreatedAtAfter(userId, OtpPurpose.EMAIL_CHANGE, hourAgo),
                otps.findFirstByUser_IdAndPurposeAndCreatedAtAfterOrderByCreatedAtAsc(userId, OtpPurpose.EMAIL_CHANGE, hourAgo),
                now);
        // กันใช้ระบบเราส่งเมลไปรบกวนอีเมลคนอื่นซ้ำ ๆ (นับทุกผู้ขอรวมกัน)
        otpCodes.checkHourly(otps.countByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfter(newEmail, EMAIL_CHANGE, hourAgo),
                otps.findFirstByEmailAndPurposeInAndUserIsNotNullAndCreatedAtAfterOrderByCreatedAtAsc(newEmail, EMAIL_CHANGE, hourAgo),
                now);

        otps.consumeAllForUser(userId, EMAIL_CHANGE, now); // ขอใหม่ / เปลี่ยนอีเมลปลายทาง → รหัสเก่าใช้ไม่ได้
        String otp = otpCodes.issue(newEmail, user, OtpPurpose.EMAIL_CHANGE, now);
        ticket.setNewEmail(newEmail);

        // ส่งไม่ผ่าน → MailDeliveryFailedException → rollback (OTP ใหม่หาย, ไม่ติด cooldown) → 503
        otpMail.sendOtp(newEmail, otp, otpCodes.ttlMinutes(), OtpPurpose.EMAIL_CHANGE);
        return new ForgotPasswordResponse(SENT_MESSAGE, otpCodes.cooldownSeconds(), otpCodes.ttlSeconds());
    }

    /** ขั้นที่ 2: OTP ถูก → เปลี่ยนอีเมล. noRollbackFor: การนับครั้งที่ OTP ผิดต้อง commit */
    @Transactional(noRollbackFor = OtpVerificationException.class)
    public AccountResponse confirm(UUID userId, String rawTicket, String otp) {
        OffsetDateTime now = OffsetDateTime.now();
        EmailChangeTicket ticket = requireTicket(userId, rawTicket, now);
        String newEmail = ticket.getNewEmail();
        Optional<PasswordResetOtp> latest =
                otps.findFirstByUser_IdAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(userId, OtpPurpose.EMAIL_CHANGE);
        // OTP ต้องเป็นของอีเมลที่ ticket นี้ขอไว้
        boolean ownerOk = newEmail != null && latest.map(r -> newEmail.equals(r.getEmail())).orElse(false);
        otpCodes.verify(latest, otp, ownerOk, now);

        // ถูกชิงไประหว่างรอ OTP → 409 (rollback ทั้งหมด รวมถึงการใช้ OTP)
        if (users.existsByEmailIgnoreCaseAndIdNot(newEmail, userId)) {
            throw new DuplicateAccountException(Map.of("newEmail", DuplicateAccountException.EMAIL_TAKEN));
        }
        User user = ticket.getUser();
        String oldEmail = user.getEmail();
        user.setEmail(newEmail);
        try {
            users.saveAndFlush(user); // unique index lower(email) เดิมกันซ้ำอีกชั้น
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateAccountException(Map.of("newEmail", DuplicateAccountException.EMAIL_TAKEN));
        }
        ticket.setUsedAt(now);

        if (oldEmail != null) {
            // OTP ลืมรหัสผ่านที่ค้างของอีเมลเดิมใช้ไม่ได้แล้ว
            otps.consumeAllForEmail(oldEmail.strip().toLowerCase(Locale.ROOT), OtpPurpose.PASSWORD_GROUP, now);
            String username = user.getUsername();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accountMail.sendEmailChangedNotice(oldEmail, username);
                }
            });
        }
        return AccountResponse.of(user, rules);
    }

    private EmailChangeTicket requireTicket(UUID userId, String rawTicket, OffsetDateTime now) {
        if (rawTicket == null || rawTicket.isBlank()) throw new EmailTicketInvalidException();
        EmailChangeTicket ticket = tickets.findByTokenHash(TokenHashing.sha256(rawTicket))
                .orElseThrow(EmailTicketInvalidException::new);
        if (!ticket.getUser().getId().equals(userId) || ticket.getUsedAt() != null || ticket.getExpiresAt().isBefore(now)) {
            throw new EmailTicketInvalidException();
        }
        return ticket;
    }

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(InvalidCredentialsException::new);
    }
}
