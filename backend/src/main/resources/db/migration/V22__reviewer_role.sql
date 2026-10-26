-- role REVIEWER: ดูหน้าแอดมินได้ทุกหน้า (GET /api/admin/**) แต่แก้อะไรไม่ได้ — บัญชีให้ผู้เชี่ยวชาญประเมินระบบ
-- (สร้าง/ลบด้วย app.reviewer.create / app.reviewer.delete ดู ReviewerAccountRunner, หรือแอดมินเปลี่ยน role ในหน้าผู้ใช้)
ALTER TABLE users DROP CONSTRAINT chk_users_role;
ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN', 'REVIEWER'));
