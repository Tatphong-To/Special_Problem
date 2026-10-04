-- V10: สุ่มเมนู ส่วนที่ 2
--   random_spin_history รองรับ guest: user_id nullable + anon_key (HMAC ของ Anonymous ID — ไม่ใช่ ID ดิบ)
--     ต้องมีอย่างใดอย่างหนึ่งเท่านั้น (บัญชี หรือ guest). เก็บแค่ว่าสุ่มได้เมนูไหน — ไม่มี preference ของ guest
--   user_recipe_likes เก็บบริบทสำหรับหน้าประวัติ: ถูกใจจากการสุ่มครั้งไหน, ความชอบจาก pop-up ณ ตอนนั้น, ที่มา

ALTER TABLE random_spin_history ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE random_spin_history ADD COLUMN anon_key VARCHAR(64);
ALTER TABLE random_spin_history
    ADD CONSTRAINT ck_random_spin_history_subject CHECK (num_nonnulls(user_id, anon_key) = 1);
CREATE INDEX idx_random_spin_history_anon_created ON random_spin_history (anon_key, created_at DESC);

ALTER TABLE user_recipe_likes
    ADD COLUMN spin_history_id UUID REFERENCES random_spin_history(id) ON DELETE SET NULL;
ALTER TABLE user_recipe_likes ADD COLUMN preference_snapshot JSONB;   -- users.food_preferences ตอนกดถูกใจ
ALTER TABLE user_recipe_likes ADD COLUMN source VARCHAR(20);          -- 'RANDOM' (อนาคต: 'SEARCH', ...)
-- ON DELETE SET NULL ต้องหาแถวที่อ้างถึงเร็ว (cleanup ลบ history ของ guest ทุกวัน)
CREATE INDEX idx_user_recipe_likes_spin_history ON user_recipe_likes (spin_history_id);
