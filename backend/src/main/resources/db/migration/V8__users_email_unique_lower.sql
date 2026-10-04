-- V8: อีเมลห้ามซ้ำแบบไม่สนตัวพิมพ์ (Register มีช่อง email แล้ว)
-- ตรวจก่อนเขียน (2026-10-02): ไม่มีอีเมลซ้ำแบบไม่สนตัวพิมพ์ใน users
-- unique index ยอมให้ email เป็น NULL ได้หลายแถว (บัญชีเก่า/บัญชีที่สมัครด้วย username อย่างเดียว)
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

-- index ธรรมดาบน lower(email) จาก V7 ซ้ำซ้อนกับตัวบนแล้ว
DROP INDEX IF EXISTS idx_users_email_lower;
