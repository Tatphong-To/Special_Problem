package com.food.backend.api.account.dto;

import com.food.backend.api.auth.validation.ValidEmail;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.Locale;

/** DTO ของการเปลี่ยนอีเมล 3 ขั้น (/api/users/me/email/*). toString ไม่มีรหัสผ่าน / ticket / OTP */
public final class EmailChangeDtos {

    private EmailChangeDtos() {
    }

    /** ขั้นที่ 0 */
    public record VerifyPasswordRequest(@NotBlank(message = "กรุณากรอกรหัสผ่าน") String currentPassword) {
        @Override
        public String toString() {
            return "VerifyPasswordRequest[currentPassword=***]";
        }
    }

    /** ticket อายุสั้น ผูกกับผู้ใช้ ใช้ได้ครั้งเดียว */
    public record TicketResponse(String ticket, long expiresInSeconds) {
        @Override
        public String toString() {
            return "TicketResponse[ticket=***, expiresInSeconds=" + expiresInSeconds + "]";
        }
    }

    /** ขั้นที่ 1 — newEmail ถูก trim + lower-case ก่อน validate */
    public record SendOtpRequest(
            @NotBlank(message = TICKET_REQUIRED) String ticket,
            @NotBlank(message = "กรุณากรอกอีเมล") @ValidEmail String newEmail
    ) {
        public SendOtpRequest {
            newEmail = newEmail == null ? null : newEmail.strip().toLowerCase(Locale.ROOT);
        }

        @Override
        public String toString() {
            return "SendOtpRequest[ticket=***, newEmail=" + newEmail + "]";
        }
    }

    /** ขั้นที่ 2 */
    public record ConfirmRequest(
            @NotBlank(message = TICKET_REQUIRED) String ticket,
            @NotBlank(message = "กรุณากรอกรหัสยืนยัน")
            @Pattern(regexp = "[0-9]{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก") String otp
    ) {
        @Override
        public String toString() {
            return "ConfirmRequest[ticket=***, otp=***]";
        }
    }

    static final String TICKET_REQUIRED = "หมดเวลายืนยันตัวตน กรุณาเริ่มใหม่";
}
