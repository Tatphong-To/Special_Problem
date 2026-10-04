-- V9: ฟีเจอร์ "สุ่มเมนู" ส่วนแรก
--   1) users.food_preferences — ค่าจาก pop-up "คุณชอบอาหารแบบไหน" (key ภาษาอังกฤษ เช่น ["spicy","noodle"])
--   2) random_spin_usage     — นับจำนวนครั้งที่กดสุ่มต่อวัน (USER = user_id, GUEST = Anonymous ID, IP = hash ของ IP)
--   3) user_recipe_likes     — เมนูที่ผู้ใช้กดถูกใจ (ใช้คำนวณโปรไฟล์ความชอบ)
--   4) random_spin_history   — เมนูที่เคยสุ่มได้ (รอบถัดไปใช้กันเมนูซ้ำ — รอบนี้แค่สร้างตาราง)

-- 1) ---------------------------------------------------------------------------------------------
ALTER TABLE users ADD COLUMN food_preferences JSONB;   -- NULL = ยังไม่เคยตั้ง

-- 2) ---------------------------------------------------------------------------------------------
-- usage_date = วันที่ตามเวลาไทย (Asia/Bangkok) คำนวณจากเวลา server เท่านั้น
-- subject_key: USER → user_id, GUEST → Anonymous ID (UUID ที่ผ่านการตรวจ HMAC แล้ว),
--              IP → HMAC-SHA256(secret, ip) แบบ hex (ไม่เก็บ IP ดิบ)
-- ตัดโควตาแบบ atomic ด้วย INSERT ... ON CONFLICT DO UPDATE ... WHERE count < limit RETURNING count
CREATE TABLE random_spin_usage (
    subject_type  VARCHAR(10)  NOT NULL CHECK (subject_type IN ('USER', 'GUEST', 'IP')),
    subject_key   VARCHAR(128) NOT NULL,
    usage_date    DATE         NOT NULL,
    count         INT          NOT NULL DEFAULT 0 CHECK (count >= 0),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_random_spin_usage UNIQUE (subject_type, subject_key, usage_date)
);
-- scheduled job ลบแถวเก่ากว่า 7 วันด้วย usage_date
CREATE INDEX idx_random_spin_usage_date ON random_spin_usage (usage_date);

-- 3) ---------------------------------------------------------------------------------------------
CREATE TABLE user_recipe_likes (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipe_id   UUID NOT NULL REFERENCES recipe(menu_id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_user_recipe_likes UNIQUE (user_id, recipe_id)
);
CREATE INDEX idx_user_recipe_likes_user_created ON user_recipe_likes (user_id, created_at DESC);

-- 4) ---------------------------------------------------------------------------------------------
CREATE TABLE random_spin_history (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipe_id   UUID NOT NULL REFERENCES recipe(menu_id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_random_spin_history_user_created ON random_spin_history (user_id, created_at DESC);
