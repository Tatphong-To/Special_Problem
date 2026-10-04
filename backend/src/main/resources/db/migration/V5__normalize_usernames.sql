-- V5: บังคับรูปแบบ username ใหม่ = a-z A-Z 0-9 ยาว 4-20 (V4 backfill จากหน้า @ ของ email แบบดิบ)
-- เฉพาะแถวที่ไม่ตรงรูปแบบ:
--   1) ตัดอักขระที่ไม่ใช่ a-z A-Z 0-9 ทิ้ง แล้วตัดเหลือ 20 ตัว (ว่างทั้งหมด → 'user')
--   2) สั้นกว่า 4 ตัว → เติม 0 ต่อท้ายจนครบ 4
--   3) ชน (ไม่สนตัวพิมพ์) กับแถวอื่น → ต่อท้ายเลข: john, john2, john3 ...
-- อัปเดตทีละแถวและเช็คชนกับสถานะปัจจุบันก่อนเสมอ → ไม่ชน unique index ux_users_username_lower (V4)

DO $$
DECLARE
    r         RECORD;
    base      TEXT;
    candidate TEXT;
    n         INT;
BEGIN
    FOR r IN
        SELECT id, username FROM users
        WHERE username !~ '^[A-Za-z0-9]{4,20}$'
        ORDER BY created_at, id
    LOOP
        base := left(regexp_replace(r.username, '[^A-Za-z0-9]', '', 'g'), 20);
        IF base = '' THEN
            base := 'user';
        END IF;
        IF length(base) < 4 THEN
            base := rpad(base, 4, '0');
        END IF;

        candidate := base;
        n := 1;
        WHILE EXISTS (SELECT 1 FROM users
                      WHERE lower(username) = lower(candidate) AND id <> r.id) LOOP
            n := n + 1;
            candidate := left(base, 20 - length(n::text)) || n::text;
        END LOOP;

        UPDATE users SET username = candidate WHERE id = r.id;
    END LOOP;
END $$;

-- ทุกแถวยาว <= 20 แล้ว → ให้ DB บังคับความยาวด้วย
ALTER TABLE users ALTER COLUMN username TYPE VARCHAR(20);
