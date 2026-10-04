-- V4: สมัครสมาชิกด้วย username (mockup Register ไม่มีช่อง email)
--  - เพิ่ม users.username + unique แบบไม่สนตัวพิมพ์ (index บน lower(username))
--  - email เลิกบังคับ (DROP NOT NULL) แต่คง column + UNIQUE ไว้ — Postgres ยอมให้ NULL ซ้ำได้หลายแถว
--    เผื่อ flow forgot-password ในอนาคตที่ต้องใช้ email (ให้ผู้ใช้เพิ่มทีหลังทางหน้าโปรไฟล์)

ALTER TABLE users ADD COLUMN username VARCHAR(50);

-- backfill user เดิม (ถ้ามี): ส่วนหน้า @ ของ email; ชนกันให้ต่อท้าย _<ลำดับ>
UPDATE users u
SET username = s.candidate
FROM (
    SELECT id,
           CASE WHEN rn = 1 THEN base ELSE left(base, 45) || '_' || rn END AS candidate
    FROM (
        SELECT id,
               left(split_part(email, '@', 1), 50) AS base,
               row_number() OVER (PARTITION BY lower(left(split_part(email, '@', 1), 50))
                                  ORDER BY created_at, id) AS rn
        FROM users
    ) ranked
) s
WHERE u.id = s.id;

ALTER TABLE users ALTER COLUMN username SET NOT NULL;
CREATE UNIQUE INDEX ux_users_username_lower ON users (lower(username));

ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
