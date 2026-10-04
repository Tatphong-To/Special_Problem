-- V7: ลืมรหัสผ่านแบบ OTP 6 หลักทางอีเมล
--   password_reset_otp   = 1 แถวต่อการกด "ส่งรหัส" 1 ครั้ง (ใช้นับ cooldown / rate limit ต่ออีเมลด้วย)
--   password_reset_token = token ชั่วคราวหลังยืนยัน OTP ผ่าน ใช้ตั้งรหัสใหม่ได้ครั้งเดียว
-- เก็บเฉพาะ hash เท่านั้น (OTP = BCrypt, reset token = SHA-256 ของค่าสุ่ม 256 bit)

CREATE TABLE password_reset_otp (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email        VARCHAR(255) NOT NULL,                              -- lower-case แล้ว
    user_id      UUID REFERENCES users(id) ON DELETE CASCADE,        -- NULL = อีเมลไม่มีในระบบ (ยังเก็บแถว
                                                                     -- เพื่อให้ cooldown/rate limit เหมือนกันทุกอีเมล)
    otp_hash     VARCHAR(255) NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL,
    attempts     INT NOT NULL DEFAULT 0,
    consumed_at  TIMESTAMPTZ,                                        -- ใช้แล้ว / ถูกแทนที่ / reset แล้ว
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_password_reset_otp_email_created ON password_reset_otp (email, created_at DESC);
CREATE INDEX idx_password_reset_otp_user_id ON password_reset_otp (user_id);

CREATE TABLE password_reset_token (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_password_reset_token_user_id ON password_reset_token (user_id);

-- forgot-password หา user ด้วยอีเมลแบบไม่สนตัวพิมพ์
CREATE INDEX idx_users_email_lower ON users (lower(email));
