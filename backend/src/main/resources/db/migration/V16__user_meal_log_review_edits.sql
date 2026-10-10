-- =========================================================
-- V16: แก้รายการมื้ออาหารในหน้าตรวจสอบเมนู (/analysis/review) ก่อนวิเคราะห์
--   รายการของวัน = เมนูที่ถูกใจวันนั้น (LIKE) + เมนูที่เพิ่มเอง (MANUAL) − รายการที่ผู้ใช้ลบ (excluded)
--   user_meal_log (V1, ยังไม่มีโค้ดเขียน — 0 แถวตอนสร้าง migration นี้) เก็บ:
--     * MANUAL: เมนูที่เพิ่มเอง 1 แถว/รายการ (menu_id + consumed_date + meal_slot)
--     * LIKE:   แถวแก้ไขของเมนูที่ถูกใจ (like_id) — excluded = ลบออกจากรายการ (ไม่ยกเลิกการถูกใจ),
--               meal_slot = มื้อที่ผู้ใช้เลือก (NULL = ตามเวลาที่กดถูกใจ). ยกเลิกถูกใจ → แถวนี้ลบตาม (CASCADE)
-- =========================================================

-- meal_type ไม่เคยถูกใช้ → เปลี่ยนชื่อให้ตรงกับ eating_analysis_meal.meal_slot (key จาก analysis-rules.yml: breakfast, lunch, dinner, late)
ALTER TABLE user_meal_log RENAME COLUMN meal_type TO meal_slot;

UPDATE user_meal_log SET source = upper(coalesce(source, 'manual'));
ALTER TABLE user_meal_log ALTER COLUMN source SET DEFAULT 'MANUAL';
ALTER TABLE user_meal_log ALTER COLUMN source SET NOT NULL;

ALTER TABLE user_meal_log ADD COLUMN excluded BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE user_meal_log ADD COLUMN like_id UUID REFERENCES user_recipe_likes(id) ON DELETE CASCADE;

ALTER TABLE user_meal_log
    ADD CONSTRAINT ck_user_meal_log_source CHECK (source IN ('LIKE', 'MANUAL', 'CHAT_SUGGESTED'));
ALTER TABLE user_meal_log
    ADD CONSTRAINT ck_user_meal_log_like CHECK ((source = 'LIKE') = (like_id IS NOT NULL));

-- เมนูที่ถูกใจ 1 รายการมีแถวแก้ไขได้แถวเดียว
CREATE UNIQUE INDEX uq_user_meal_log_like ON user_meal_log (like_id) WHERE like_id IS NOT NULL;
