-- V6: Remember Me — refresh token ที่ออกตอนติ๊ก "จำฉัน" อายุยาวกว่า (jwt.refresh-token-ttl-remember)
-- เก็บ flag ไว้ที่ token เพื่อให้ตอน rotate (/api/auth/refresh) ออกตัวใหม่ด้วยอายุแบบเดิมต่อไป
ALTER TABLE refresh_tokens ADD COLUMN remember_me BOOLEAN NOT NULL DEFAULT false;
