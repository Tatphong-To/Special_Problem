-- หมู่อาหาร (อาหารหลัก 5 หมู่ของไทย) ของวัตถุดิบ — ใช้คำนวณหมู่อาหารของเมนู (union ของวัตถุดิบ)
-- ข้อมูลมาจาก scraper/data/match/ingredient_food_group.csv (กฎคำสำคัญ + LLM) โหลดด้วย
--   python -m scraper.processing.load.db_loader --food-groups [--commit]
-- วัตถุดิบหนึ่งตัวมีได้หลายหมู่; เครื่องปรุง/สมุนไพร/น้ำ ไม่มีแถว
CREATE TABLE ingredient_food_group (
    ingredient_id uuid         NOT NULL REFERENCES ingredient_master (id) ON DELETE CASCADE,
    food_group    varchar(10)  NOT NULL,
    source        varchar(10)  NOT NULL,          -- rule | llm | manual
    confidence    numeric(3, 2),
    created_at    timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (ingredient_id, food_group),
    CONSTRAINT ck_ingredient_food_group_group
        CHECK (food_group IN ('protein', 'carb', 'mineral', 'vitamin', 'fat')),
    CONSTRAINT ck_ingredient_food_group_source
        CHECK (source IN ('rule', 'llm', 'manual')),
    CONSTRAINT ck_ingredient_food_group_confidence
        CHECK (confidence IS NULL OR (confidence >= 0 AND confidence <= 1))
);

CREATE INDEX idx_ingredient_food_group_group ON ingredient_food_group (food_group);
