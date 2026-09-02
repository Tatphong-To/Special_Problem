-- =========================================================
-- V2 — recipe_ingredient: อนุญาตให้วัตถุดิบตัวเดียวกันปรากฏได้หลายครั้งในสูตรเดียว
--      ถ้าอยู่คนละ position
--
-- เหตุผล: ข้อมูล scrape จริง (Aroifin) มีสูตรที่ใช้วัตถุดิบเดียวกันหลายขั้นตอน
--   เช่น "เกลือ" ตอนหมัก 200 ก. + "เกลือ" ตอนปรุง 10 ก. ในสูตรเดียว
--   (49 คู่ / 39 recipes — พบจาก Phase 1.9 profiler, ดู docs/PROGRESS.md 2026-09-02)
--   ingredient_key ยุบ "เกลือ (สำหรับหมัก)" กับ "เกลือ" เป็นตัวเดียวถูกต้อง
--   → ต้องแยกด้วย position ซึ่ง clean CSV (recipe_ingredients.csv) มีอยู่แล้ว
--
-- V1 UNIQUE (menu_id, ingredient_id) → เปลี่ยนเป็น UNIQUE (menu_id, ingredient_id, position)
-- (position ซ้ำด้วย = ยัง block junk duplicate ตามเดิม)
-- =========================================================

-- ⚠️ ก่อน apply migration นี้: ยืนยันชื่อ constraint เดิมให้ตรงกับ DB จริงก่อน
--    psql:  \d recipe_ingredient
--    หรือ:  SELECT conname FROM pg_constraint
--           WHERE conrelid = 'recipe_ingredient'::regclass AND contype = 'u';
--    ชื่อที่คาดไว้ (PostgreSQL auto-name) = recipe_ingredient_menu_id_ingredient_id_key
--    ถ้าไม่ตรง → แก้บรรทัด DROP CONSTRAINT ด้านล่างให้ตรงชื่อจริงก่อนรัน

-- 1) เพิ่มคอลัมน์ position (V1 ไม่มี — ตารางยังว่างเพราะยังไม่ได้ load ข้อมูล)
ALTER TABLE recipe_ingredient
    ADD COLUMN position INT NOT NULL DEFAULT 1;

-- 2) ตัด unique constraint เดิม (menu_id, ingredient_id)
ALTER TABLE recipe_ingredient
    DROP CONSTRAINT recipe_ingredient_menu_id_ingredient_id_key;

-- 3) unique constraint ใหม่ที่รวม position
ALTER TABLE recipe_ingredient
    ADD CONSTRAINT uq_recipe_ingredient_position
    UNIQUE (menu_id, ingredient_id, position);
