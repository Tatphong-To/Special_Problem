-- วิเคราะห์พฤติกรรมการกิน (หน้า /analysis): งานวิเคราะห์ 1 ครั้ง = 1 แถว ทำแบบ async ตามขั้น
--   PENDING → FOOD_GROUPS (ขั้น 1 หมู่อาหาร) → RISK (ขั้น 2 คะแนน + BMI) → SUMMARY (ขั้น 3 คำแนะนำ + เมนูแนะนำ) → DONE | FAILED
-- คะแนน / หมู่อาหาร / BMI คำนวณด้วยโค้ด (กฎใน analysis-rules.yml); LLM เขียนแค่ advice (สำรองด้วย template)
CREATE TABLE eating_analysis (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    analysis_date        date         NOT NULL,                  -- วันที่ของมื้อที่วิเคราะห์ (เวลาไทย)
    status               varchar(20)  NOT NULL DEFAULT 'PENDING',
    step                 integer      NOT NULL DEFAULT 0,        -- ขั้นปัจจุบัน 0-3
    weight_kg            numeric(5, 1) NOT NULL,
    height_cm            numeric(5, 1) NOT NULL,
    age                  integer      NOT NULL,
    gender               varchar(10)  NOT NULL,
    bmi                  numeric(4, 1),
    bmi_category         varchar(30),
    food_groups          jsonb,                                  -- {"present":[...],"missing":[...]}
    score_beneficial     integer,
    score_limit          integer,
    score_sweet_fat_salt integer,
    score_pattern        integer,
    total_score          integer,
    level                varchar(20),                            -- EXCELLENT | GOOD | FAIR | IMPROVE
    advice               text,
    advice_source        varchar(10),                            -- llm | template
    llm_model            varchar(60),
    answers              jsonb        NOT NULL DEFAULT '{}'::jsonb,
    failure_reason       varchar(200),
    created_at           timestamptz  NOT NULL DEFAULT now(),
    finished_at          timestamptz,
    CONSTRAINT ck_eating_analysis_status
        CHECK (status IN ('PENDING', 'FOOD_GROUPS', 'RISK', 'SUMMARY', 'DONE', 'FAILED')),
    CONSTRAINT ck_eating_analysis_step CHECK (step BETWEEN 0 AND 3),
    CONSTRAINT ck_eating_analysis_gender CHECK (gender IN ('male', 'female', 'other')),
    CONSTRAINT ck_eating_analysis_advice_source CHECK (advice_source IS NULL OR advice_source IN ('llm', 'template')),
    CONSTRAINT ck_eating_analysis_scores CHECK (
        (score_beneficial IS NULL OR score_beneficial BETWEEN 0 AND 25)
        AND (score_limit IS NULL OR score_limit BETWEEN 0 AND 25)
        AND (score_sweet_fat_salt IS NULL OR score_sweet_fat_salt BETWEEN 0 AND 25)
        AND (score_pattern IS NULL OR score_pattern BETWEEN 0 AND 25)
        AND (total_score IS NULL OR total_score BETWEEN 0 AND 100))
);

CREATE INDEX idx_eating_analysis_user_date ON eating_analysis (user_id, analysis_date DESC, created_at DESC);
CREATE INDEX idx_eating_analysis_user_created ON eating_analysis (user_id, created_at DESC);

-- snapshot เมนูที่ใช้วิเคราะห์ (เมนูที่ถูกใจของวันนั้น) — เมนูถูกลบภายหลัง ผลเดิมยังอ่านได้จาก menu_name
CREATE TABLE eating_analysis_meal (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id uuid         NOT NULL REFERENCES eating_analysis (id) ON DELETE CASCADE,
    recipe_id   uuid         REFERENCES recipe (menu_id) ON DELETE SET NULL,
    menu_name   text         NOT NULL,
    meal_slot   varchar(20)  NOT NULL,
    liked_at    timestamptz  NOT NULL,
    food_groups jsonb        NOT NULL DEFAULT '[]'::jsonb,
    position    integer      NOT NULL
);

CREATE INDEX idx_eating_analysis_meal_analysis ON eating_analysis_meal (analysis_id, position);

-- เมนูแนะนำ (เลือกด้วยโค้ดจาก DB) เรียงตาม rank
CREATE TABLE eating_analysis_recommendation (
    analysis_id uuid    NOT NULL REFERENCES eating_analysis (id) ON DELETE CASCADE,
    recipe_id   uuid    NOT NULL REFERENCES recipe (menu_id) ON DELETE CASCADE,
    rank        integer NOT NULL,
    PRIMARY KEY (analysis_id, rank)
);
