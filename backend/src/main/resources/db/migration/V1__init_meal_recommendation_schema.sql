-- =========================================================
-- Meal Recommendation System - Initial Schema
-- Flyway migration: V1__init_meal_recommendation_schema.sql
-- =========================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto"; -- สำหรับ gen_random_uuid()

-- =========================================================
-- 1. USERS
-- =========================================================
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    display_name    VARCHAR(100),
    age             INT,
    gender          VARCHAR(20),
    height_cm       NUMERIC(5,2),
    weight_kg       NUMERIC(5,2),
    activity_level  VARCHAR(30),        -- sedentary, light, moderate, active
    diet_goal       VARCHAR(50),        -- lose_weight, gain_muscle, maintain, control_diabetes
    diet_type       VARCHAR(30),        -- vegan, vegetarian, halal, none
    allergies       JSONB DEFAULT '[]', -- ["shrimp", "peanut"]
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- เก็บ refresh token แยก เพื่อ revoke ได้ (access token เป็น JWT stateless)
CREATE TABLE refresh_tokens (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash      VARCHAR(255) NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    revoked         BOOLEAN NOT NULL DEFAULT false,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens(user_id);

-- =========================================================
-- 1.5 USER PREFERENCE (แยกออกมาจาก users เพราะเก็บค่าความชอบเยอะ)
-- =========================================================
CREATE TABLE user_preference (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,

    -- รสชาติ
    spice_level             VARCHAR(20),          -- none, mild, medium, high
    taste_preference        JSONB DEFAULT '[]',    -- ["เปรี้ยว","หวาน","เค็ม"]

    -- ประเภทอาหารที่ชอบ/ไม่ชอบ
    favorite_cuisine        JSONB DEFAULT '[]',    -- ["isan","thai"]
    disliked_cuisine        JSONB DEFAULT '[]',    -- ["seafood"]

    -- ราคาที่รับได้
    price_min               NUMERIC(10,2),
    price_max               NUMERIC(10,2),

    -- เผื่ออนาคตอยากเพิ่ม field โดยไม่ต้อง migrate schema บ่อย
    extra_preferences       JSONB DEFAULT '{}',

    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_user_preference_user_id ON user_preference(user_id);
CREATE INDEX idx_user_preference_favorite_cuisine ON user_preference USING GIN (favorite_cuisine);
CREATE INDEX idx_user_preference_disliked_cuisine ON user_preference USING GIN (disliked_cuisine);

-- =========================================================
-- 2. RECIPE (scraped menu data)
-- =========================================================
CREATE TABLE recipe (
    menu_id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    menu_name           VARCHAR(255) NOT NULL,
    tags                JSONB DEFAULT '[]',   -- ["ทอด","อีสาน","เผ็ด"]
    description         TEXT,
    image_url           VARCHAR(500),
    servings            INT,
    instructions        TEXT,                  -- ขั้นตอนดิบจาก scraping (ยังไม่แตกเป็นตาราง)
    prep_time_minutes   INT,
    cook_time_minutes   INT,
    state               VARCHAR(30),           -- published, draft, removed
    quality             VARCHAR(30),           -- ผลตรวจสอบคุณภาพข้อมูล
    recipe_type         VARCHAR(50),
    published_at        TIMESTAMPTZ,
    source              VARCHAR(100),
    source_url          VARCHAR(500),
    scraped_at          TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_recipe_tags ON recipe USING GIN (tags);
CREATE INDEX idx_recipe_menu_name ON recipe USING GIN (to_tsvector('simple', menu_name));

-- =========================================================
-- 3. INGREDIENT MASTER (วัตถุดิบแบบ canonical)
-- =========================================================
CREATE TABLE ingredient_master (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name            VARCHAR(150) NOT NULL UNIQUE,  -- เช่น "กระเทียม"
    category        VARCHAR(80),                   -- เช่น "เครื่องเทศ", "เนื้อสัตว์"
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- แตกจาก recipe.ingredients เดิมให้เป็นความสัมพันธ์ many-to-many
CREATE TABLE recipe_ingredient (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    menu_id         UUID NOT NULL REFERENCES recipe(menu_id) ON DELETE CASCADE,
    ingredient_id   UUID NOT NULL REFERENCES ingredient_master(id) ON DELETE RESTRICT,
    quantity        NUMERIC(8,2),
    unit            VARCHAR(30),        -- กรัม, ช้อนโต๊ะ, กลีบ, ฟอง
    UNIQUE (menu_id, ingredient_id)
);
CREATE INDEX idx_recipe_ingredient_menu ON recipe_ingredient(menu_id);
CREATE INDEX idx_recipe_ingredient_ingredient ON recipe_ingredient(ingredient_id);

-- =========================================================
-- 3.5 FOOD NUTRITION DATABASE (scraped, per serving)
-- =========================================================

-- หัวอาหาร 1 รายการ (1 food_slug = 1 อาหาร อาจมีหลาย serving)
CREATE TABLE food_item (
    food_slug       VARCHAR(255) PRIMARY KEY,   -- unique key จาก source
    food_name_en    VARCHAR(255),
    food_name_th    VARCHAR(255),
    food_url        VARCHAR(500),
    source          VARCHAR(50),                -- เช่น nutritionix, fatsecret
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_food_item_name_th ON food_item USING GIN (to_tsvector('simple', food_name_th));
CREATE INDEX idx_food_item_name_en ON food_item USING GIN (to_tsvector('simple', food_name_en));

-- โภชนาการต่อหน่วยเสิร์ฟ (1 food_slug มีได้หลายแถว ตาม serving_index)
CREATE TABLE food_nutrition_serving (
    id                          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    food_slug                   VARCHAR(255) NOT NULL REFERENCES food_item(food_slug) ON DELETE CASCADE,
    serving_text                VARCHAR(150),       -- เช่น "1 cup, cooked"
    serving_value               NUMERIC(10,3),       -- ค่าตัวเลขของ serving เช่น 195 (กรัม)
    serving_index               INT NOT NULL,        -- ลำดับ serving ของอาหารนี้ (0,1,2,...)
    calories_kcal               NUMERIC(8,2),
    fat_g                       NUMERIC(8,2),
    saturated_fat_g             NUMERIC(8,2),
    polyunsaturated_fat_g       NUMERIC(8,2),
    monounsaturated_fat_g       NUMERIC(8,2),
    trans_fat_g                 NUMERIC(8,2),
    cholesterol_mg              NUMERIC(8,2),
    sodium_mg                   NUMERIC(8,2),
    potassium_mg                NUMERIC(8,2),
    carbohydrate_g               NUMERIC(8,2),
    fiber_g                     NUMERIC(8,2),
    sugar_g                     NUMERIC(8,2),
    protein_g                   NUMERIC(8,2),
    vitamin_a_dv                NUMERIC(6,2),
    vitamin_c_dv                NUMERIC(6,2),
    calcium_dv                  NUMERIC(6,2),
    iron_dv                     NUMERIC(6,2),
    vitamin_d_dv                NUMERIC(6,2),
    vitamin_b6_dv               NUMERIC(6,2),
    vitamin_b12_dv              NUMERIC(6,2),
    magnesium_dv                NUMERIC(6,2),
    page_number                 INT,
    scrape_datetime              TIMESTAMPTZ,
    UNIQUE (food_slug, serving_index)
);
CREATE INDEX idx_food_nutrition_serving_slug ON food_nutrition_serving(food_slug);

-- จับคู่วัตถุดิบ (ingredient_master) เข้ากับอาหารในฐานโภชนาการ (food_item)
-- ต้องแยกตารางเพราะเป็นการ match แบบ fuzzy/manual คล้าย product matching
-- confidence ใช้เก็บผลจาก matching algorithm เพื่อให้ทีมตรวจทานรายการที่มั่นใจต่ำได้
CREATE TABLE ingredient_food_mapping (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ingredient_id       UUID NOT NULL REFERENCES ingredient_master(id) ON DELETE CASCADE,
    food_slug           VARCHAR(255) NOT NULL REFERENCES food_item(food_slug) ON DELETE CASCADE,
    serving_index       INT,        -- ใช้ serving ไหนเป็นค่าอ้างอิงหลัก (nullable ถ้ายังไม่กำหนด)
    match_confidence    NUMERIC(4,3), -- 0.000 - 1.000 ผลจาก matching algorithm
    verified            BOOLEAN NOT NULL DEFAULT false,
    UNIQUE (ingredient_id, food_slug)
);
CREATE INDEX idx_ingredient_food_mapping_ingredient ON ingredient_food_mapping(ingredient_id);

-- =========================================================
-- 4. PRODUCT (scraped จาก Lotus/BigC ฯลฯ)
-- =========================================================
CREATE TABLE product (
    product_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ingredient_id   UUID REFERENCES ingredient_master(id) ON DELETE SET NULL, -- ผลจากการ match
    product_name    VARCHAR(255) NOT NULL,
    category        VARCHAR(100),
    price           NUMERIC(10,2),
    original_price  NUMERIC(10,2),
    image_url       VARCHAR(500),
    source_url      VARCHAR(500),
    source          VARCHAR(50),        -- lotus, bigc, ...
    scraped_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_product_ingredient_id ON product(ingredient_id);
CREATE INDEX idx_product_source ON product(source);

-- =========================================================
-- 5. USER HISTORY
-- =========================================================

-- รวม search/view/like/save เป็น event เดียว แยกด้วย activity_type
-- menu_id และ search_query เป็น nullable เพราะแต่ละ type ใช้ column ต่างกัน:
--   SEARCH  -> search_query มีค่า, menu_id เป็น null
--   VIEW/LIKE/SAVE -> menu_id มีค่า, search_query เป็น null
CREATE TABLE user_activity_log (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    activity_type   VARCHAR(20) NOT NULL,   -- SEARCH, VIEW, LIKE, SAVE, DISLIKE
    menu_id         UUID REFERENCES recipe(menu_id) ON DELETE CASCADE,
    search_query    TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_activity_log_user_time ON user_activity_log(user_id, created_at DESC);
CREATE INDEX idx_activity_log_menu ON user_activity_log(menu_id);
CREATE INDEX idx_activity_log_type ON user_activity_log(activity_type);

-- บันทึกมื้อที่กินจริง (ใช้คำนวณโภชนาการ)
CREATE TABLE user_meal_log (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    menu_id         UUID REFERENCES recipe(menu_id) ON DELETE SET NULL, -- nullable กรณีกรอกเอง ไม่ผูกเมนูในระบบ
    custom_food_name VARCHAR(255),        -- กรณีไม่มี menu_id
    servings        NUMERIC(5,2) NOT NULL DEFAULT 1,
    meal_type       VARCHAR(20),          -- breakfast, lunch, dinner, snack
    consumed_date   DATE NOT NULL,
    consumed_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    source          VARCHAR(20) DEFAULT 'manual' -- manual, chat_suggested
);
CREATE INDEX idx_meal_log_user_date ON user_meal_log(user_id, consumed_date DESC);