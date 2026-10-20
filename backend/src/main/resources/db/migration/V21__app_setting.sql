-- ค่าตั้งที่แอดมินแก้ได้ (/admin/settings) — ไม่มีแถว = ใช้ค่าเริ่มต้นจาก application.yml / ai-recommend-rules.yml
-- key: random.user-daily-limit, random.guest-daily-limit, ai.user-daily-limit, ai.guest-daily-limit,
--      non-meal.exclude (boolean), non-meal.categories (array ของประเภทใน non-meal-recipes.txt)
CREATE TABLE app_setting (
    key        VARCHAR(80) PRIMARY KEY,
    value      JSONB       NOT NULL,
    updated_by UUID REFERENCES users (id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
