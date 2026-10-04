-- V12: เปลี่ยนอีเมลจากหน้าโปรไฟล์ = ยืนยันรหัสผ่าน (ticket) → OTP ไปที่อีเมลใหม่ → confirm
--
-- password_reset_otp.purpose: ใช้ตาราง OTP เดิมร่วมกันทุก flow แต่นับโควตาแยกกลุ่ม
--   PASSWORD_RESET  = ลืมรหัสผ่าน (หน้า Login)          ┐ กลุ่มรหัสผ่าน: cooldown / โควตาต่ออีเมลร่วมกัน
--   PASSWORD_CHANGE = เปลี่ยนรหัสผ่านจากหน้าโปรไฟล์      ┘ (กันสลับขอสองทางเพื่อหลบโควตา)
--   EMAIL_CHANGE    = ยืนยันอีเมลใหม่ (email = อีเมลปลายทางที่จะเปลี่ยนไป, user_id = ผู้ขอ) — โควตาแยก
-- แถวเดิมทั้งหมดเป็นของ flow รหัสผ่าน → PASSWORD_RESET (อยู่กลุ่มเดียวกับ PASSWORD_CHANGE อยู่แล้ว)
ALTER TABLE password_reset_otp
    ADD COLUMN purpose VARCHAR(20) NOT NULL DEFAULT 'PASSWORD_RESET';
ALTER TABLE password_reset_otp
    ADD CONSTRAINT ck_password_reset_otp_purpose
        CHECK (purpose IN ('PASSWORD_RESET', 'PASSWORD_CHANGE', 'EMAIL_CHANGE'));
CREATE INDEX idx_password_reset_otp_purpose_email_created ON password_reset_otp (purpose, email, created_at DESC);
CREATE INDEX idx_password_reset_otp_user_purpose_created ON password_reset_otp (user_id, purpose, created_at DESC);

-- ticket หลังยืนยันรหัสผ่านปัจจุบัน (ขั้นที่ 0) — อายุสั้น ผูกกับ user ใช้ได้ครั้งเดียว เก็บเฉพาะ SHA-256
CREATE TABLE email_change_ticket (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    new_email   VARCHAR(255),                       -- อีเมลที่ส่ง OTP ไปล่าสุด (lower-case) — NULL = ยังไม่ส่ง
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,                        -- เปลี่ยนอีเมลสำเร็จ / ถูกแทนที่ด้วย ticket ใหม่
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_email_change_ticket_user_id ON email_change_ticket (user_id);
