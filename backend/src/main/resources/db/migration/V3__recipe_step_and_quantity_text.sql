-- =========================================================
-- V3 — รองรับ DB loading (Phase 3) จาก clean CSV ของ scraper
--
--  1. recipe_step : clean data มี recipe_steps.csv (4,311 แถว) แยกเป็นขั้นตอน
--     ส่วน V1 มีแค่ recipe.instructions (TEXT ก้อนเดียว) → เพิ่มตารางแตกขั้นตอน
--  2. recipe_ingredient.quantity_text : clean data เก็บปริมาณเป็นข้อความอิสระ
--     ("1,000 กรัม", "2/3 ช้อนชา", "ตามชอบ") ที่ parse เป็นตัวเลข/หน่วยไม่ได้เสมอ
--     → เก็บข้อความดิบไว้คู่กับ quantity/unit (parse ได้ก็เติม, ไม่ได้ก็ NULL)
--
--  หมายเหตุ: ใช้ชื่อคอลัมน์ menu_id (อ้าง recipe(menu_id)) ให้ตรงกับ recipe_ingredient,
--  user_activity_log, user_meal_log ที่อ้าง recipe ด้วยชื่อนี้ทั้งหมด
-- =========================================================

CREATE TABLE recipe_step (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    menu_id      UUID NOT NULL REFERENCES recipe(menu_id) ON DELETE CASCADE,
    step_number  INT NOT NULL,
    instruction  TEXT NOT NULL,
    UNIQUE (menu_id, step_number)
);
CREATE INDEX idx_recipe_step_menu ON recipe_step(menu_id);

ALTER TABLE recipe_ingredient
    ADD COLUMN quantity_text VARCHAR(200);
