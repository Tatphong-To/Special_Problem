package com.food.backend.api.account;

import com.food.backend.api.account.dto.AccountResponse;
import com.food.backend.api.account.dto.EmailChangeDtos.ConfirmRequest;
import com.food.backend.api.account.dto.EmailChangeDtos.SendOtpRequest;
import com.food.backend.api.account.dto.EmailChangeDtos.TicketResponse;
import com.food.backend.api.account.dto.EmailChangeDtos.VerifyPasswordRequest;
import com.food.backend.api.account.dto.ResetMyPasswordRequest;
import com.food.backend.api.account.dto.VerifyMyOtpRequest;
import com.food.backend.api.auth.dto.ForgotPasswordResponse;
import com.food.backend.api.auth.dto.VerifyOtpResponse;
import com.food.backend.api.account.dto.ProfileFields;
import com.food.backend.api.auth.dto.MessageResponse;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.account.AccountService;
import com.food.backend.service.account.EmailChangeService;
import com.food.backend.service.auth.PasswordResetService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * หน้า "บัญชีของฉัน" (ต้องใส่ JWT). 400 = error รายช่อง (fieldErrors), 409 = username/อีเมลซ้ำ,
 * 429 = ยืนยันรหัสผ่านผิดเกินกำหนด / ขอ OTP ถี่เกิน, 503 = อัปโหลดรูป / ส่งเมลไม่ได้.
 */
@RestController
@RequestMapping("/api/users/me")
@Tag(name = "Account", description = "บัญชีของฉัน: ข้อมูลส่วนตัว / อีเมล / รหัสผ่าน / รูปโปรไฟล์")
public class AccountController {

    private final AccountService accounts;
    private final PasswordResetService passwordReset;
    private final EmailChangeService emailChange;

    public AccountController(AccountService accounts, PasswordResetService passwordReset,
                             EmailChangeService emailChange) {
        this.accounts = accounts;
        this.passwordReset = passwordReset;
        this.emailChange = emailChange;
    }

    @GetMapping
    public AccountResponse me(@AuthenticationPrincipal AuthPrincipal principal) {
        return accounts.get(principal.userId());
    }

    /**
     * partial update ของ username / อายุ / เพศ / น้ำหนัก / ส่วนสูง / อาหารที่แพ้ (ไม่รวมอีเมล):
     * ช่องที่ไม่ได้ส่ง = ไม่เปลี่ยน, ส่ง null ชัดเจน = ล้างค่า (username ล้างไม่ได้ → 400). กฎของแต่ละช่องดู {@link ProfileFields}
     */
    @PatchMapping
    public AccountResponse update(@AuthenticationPrincipal AuthPrincipal principal,
                                  @RequestBody com.fasterxml.jackson.databind.JsonNode request) {
        return accounts.updateProfile(principal.userId(), request);
    }

    // ---- เปลี่ยน / เพิ่มอีเมล: รหัสผ่านปัจจุบัน → ticket → OTP ที่อีเมลใหม่ → confirm ----

    /** ขั้นที่ 0 — 400 currentPassword = รหัสผิด, 429 = ผิดเกินกำหนด */
    @PostMapping("/email/verify-password")
    public TicketResponse verifyPasswordForEmail(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody VerifyPasswordRequest request) {
        return emailChange.verifyPassword(principal.userId(), request.currentPassword());
    }

    /**
     * ขั้นที่ 1 — ส่ง OTP ไปที่อีเมลใหม่. 400 EMAIL_TICKET_INVALID = ticket หมดอายุ/ใช้แล้ว (เริ่มใหม่),
     * 400 newEmail = รูปแบบผิด/เป็นอีเมลเดิม, 409 newEmail = ซ้ำบัญชีอื่น, 429 = cooldown/โควตา, 503 = ส่งเมลไม่ได้.
     */
    @PostMapping("/email/otp")
    public ForgotPasswordResponse sendEmailOtp(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody SendOtpRequest request) {
        return emailChange.sendOtp(principal.userId(), request.ticket(), request.newEmail());
    }

    /** ขั้นที่ 2 — OTP ถูก → เปลี่ยนอีเมล; 409 = อีเมลถูกบัญชีอื่นใช้ไประหว่างรอ */
    @PostMapping("/email/confirm")
    public AccountResponse confirmEmail(@AuthenticationPrincipal AuthPrincipal principal,
                                        @Valid @RequestBody ConfirmRequest request) {
        return emailChange.confirm(principal.userId(), request.ticket(), request.otp());
    }

    // ---- เปลี่ยนรหัสผ่านด้วย OTP ทางอีเมล (กฎ/ตาราง/โควตาเดียวกับลืมรหัสผ่าน) ----

    /**
     * ส่ง OTP ไปที่อีเมลของบัญชีนี้ (ไม่รับอีเมลจาก request — body ใด ๆ ถูกเพิกเฉย).
     * 400 = บัญชียังไม่มีอีเมล, 429 = cooldown / เกินโควตา, 503 = ส่งเมลไม่สำเร็จ.
     */
    @PostMapping("/password/otp")
    public ForgotPasswordResponse requestPasswordOtp(@AuthenticationPrincipal AuthPrincipal principal) {
        return passwordReset.requestOtpForUser(principal.userId());
    }

    @PostMapping("/password/verify-otp")
    public VerifyOtpResponse verifyPasswordOtp(@AuthenticationPrincipal AuthPrincipal principal,
                                              @Valid @RequestBody VerifyMyOtpRequest request) {
        return passwordReset.verifyOtpForUser(principal.userId(), request.otp());
    }

    /** ตั้งรหัสใหม่ — revoke refresh token ทุก session ยกเว้นตัวที่ส่งมา (session ปัจจุบัน) */
    @PostMapping("/password/reset")
    public MessageResponse resetPassword(@AuthenticationPrincipal AuthPrincipal principal,
                                         @Valid @RequestBody ResetMyPasswordRequest request) {
        passwordReset.resetPasswordForUser(principal.userId(), request.resetToken(), request.newPassword(),
                request.refreshToken());
        return new MessageResponse("เปลี่ยนรหัสผ่านแล้ว อุปกรณ์อื่นจะต้องเข้าสู่ระบบใหม่");
    }

    /** multipart field "file": JPEG / PNG / WebP ไม่เกิน 5MB */
    @PostMapping(path = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AccountResponse uploadAvatar(@AuthenticationPrincipal AuthPrincipal principal,
                                        @RequestParam(name = "file", required = false) MultipartFile file) {
        return accounts.uploadAvatar(principal.userId(), file);
    }

    @DeleteMapping("/avatar")
    public AccountResponse deleteAvatar(@AuthenticationPrincipal AuthPrincipal principal) {
        return accounts.deleteAvatar(principal.userId());
    }
}
