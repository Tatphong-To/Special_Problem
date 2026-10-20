-- ชั้นทับของแอดมินบนข้อมูลเมนูที่ scrape มา (/admin/menus) — แยกจากตาราง recipe:
-- rescrape / recipe_refresh แก้ recipe (คง menu_id) แล้วค่าของแอดมินยังอยู่ และทุกส่วนของระบบอ่านค่าที่ทับแล้ว
-- ค่า NULL = ใช้ค่าต้นทาง; ย้อนการแก้ไข = ตั้งกลับเป็น NULL (แถวที่ไม่เหลือค่าทับถูกลบ)
CREATE TABLE recipe_override (
    menu_id           UUID PRIMARY KEY REFERENCES recipe (menu_id) ON DELETE CASCADE,
    -- HIDDEN = ซ่อนจากการแนะนำทุกจุด + ค้นหา; SHOWN = แสดงแม้อยู่ในรายการซ่อนจากไฟล์ (suspect / ไม่ใช่มื้ออาหาร)
    visibility        VARCHAR(10) CHECK (visibility IN ('HIDDEN', 'SHOWN')),
    visibility_reason TEXT,
    short_name        VARCHAR(100),
    tags              JSONB CHECK (tags IS NULL OR jsonb_typeof(tags) = 'array'),
    -- รูปที่แอดมินอัปโหลด (Cloudinary kinrai/recipes/recipe_{id}) + เครดิต {site, photographer, url, ...}
    cdn_image_url     VARCHAR(500),
    image_credit      JSONB,
    -- ไว้ย้อนรูป: {"sourcePublicId": "kinrai/recipes/recipe_{id}_source" | null, "manifest": แถวเดิมใน manifest.csv | null}
    image_backup      JSONB,
    updated_by        UUID REFERENCES users (id) ON DELETE SET NULL,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_recipe_override_visibility ON recipe_override (visibility) WHERE visibility IS NOT NULL;
