-- ระบบแอดมิน (/admin): role ของผู้ใช้, การระงับบัญชี และประวัติการแก้ไขของแอดมิน
-- role: USER (ค่าเริ่มต้น) | ADMIN — ไม่มีหน้าสมัครเป็นแอดมิน (แอดมินคนแรกตั้งด้วย app.admin.grant ดู AdminBootstrapRunner)
ALTER TABLE users ADD COLUMN role VARCHAR(10) NOT NULL DEFAULT 'USER';
ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN'));

-- ระงับบัญชี: ไม่ null = login / refresh ไม่ได้ และ access token เดิมใช้ไม่ได้ทันที
ALTER TABLE users ADD COLUMN suspended_at TIMESTAMPTZ;

-- ทุกการแก้ไขของแอดมิน (ค่าก่อน/หลัง + เหตุผล). admin_id = null เมื่อแอดมินถูกลบ หรือแก้ผ่านสคริปต์ตั้งแอดมินคนแรก
CREATE TABLE admin_audit_log (
    id          BIGSERIAL PRIMARY KEY,
    admin_id    UUID REFERENCES users (id) ON DELETE SET NULL,
    action      VARCHAR(50)  NOT NULL,
    target_type VARCHAR(30)  NOT NULL,
    target_id   VARCHAR(100),
    before      JSONB,
    after       JSONB,
    reason      TEXT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_admin_audit_log_created ON admin_audit_log (created_at DESC);
CREATE INDEX idx_admin_audit_log_admin ON admin_audit_log (admin_id, created_at DESC);
CREATE INDEX idx_admin_audit_log_target ON admin_audit_log (target_type, target_id);
