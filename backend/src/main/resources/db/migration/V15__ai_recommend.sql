-- แนะนำเมนูด้วย AI แบบแชต (/recommend/ai)
--   1) ai_recommend_history — เมนูที่แสดงให้ผู้ใช้เห็นจริง ใช้กันซ้ำ/วนรอบ (เก็บแค่ id เมนู ไม่เก็บข้อความ/ความชอบ)
--      user_id = ผู้ใช้ login, anon_key = HMAC ของ Anonymous ID (guest) — ต้องมีอย่างใดอย่างหนึ่ง
--      แถวของ guest เก่ากว่า 30 วันถูกลบด้วย cleanup job
--   2) ai_chat_usage — นับข้อความต่อวัน (โควตา) แบบ atomic เหมือน random_spin_usage แต่แยกตาราง
CREATE TABLE ai_recommend_history (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid        REFERENCES users (id) ON DELETE CASCADE,
    anon_key   varchar(64),
    recipe_id  uuid        NOT NULL REFERENCES recipe (menu_id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_ai_recommend_history_subject CHECK (num_nonnulls(user_id, anon_key) = 1)
);

CREATE INDEX idx_ai_recommend_history_user_created ON ai_recommend_history (user_id, created_at DESC);
CREATE INDEX idx_ai_recommend_history_anon_created ON ai_recommend_history (anon_key, created_at DESC);

-- usage_date = วันที่ตามเวลาไทย; subject_key: USER → user_id, GUEST → Anonymous ID, IP → HMAC ของ IP
CREATE TABLE ai_chat_usage (
    subject_type varchar(10)  NOT NULL CHECK (subject_type IN ('USER', 'GUEST', 'IP')),
    subject_key  varchar(128) NOT NULL,
    usage_date   date         NOT NULL,
    count        int          NOT NULL DEFAULT 0 CHECK (count >= 0),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_ai_chat_usage UNIQUE (subject_type, subject_key, usage_date)
);

CREATE INDEX idx_ai_chat_usage_date ON ai_chat_usage (usage_date);
