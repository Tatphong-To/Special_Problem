-- รูปเมนูของเราเอง (Cloudinary kinrai/recipes) แทนรูปจาก aroifin.com — image_url เดิมเก็บไว้ ห้ามทับ
-- เขียนโดย scraper/processing/load/recipe_images.py เท่านั้น (dry-run default, --commit = pg_dump ก่อน)
ALTER TABLE recipe
    ADD COLUMN cdn_image_url varchar(500),
    ADD COLUMN image_credit  jsonb;

COMMENT ON COLUMN recipe.cdn_image_url IS 'secure_url ของรูปเมนูบน Cloudinary (public_id kinrai/recipes/recipe_{menu_id}) — null = ยังไม่มีรูป (หน้าเว็บแสดงภาพสำรอง)';
COMMENT ON COLUMN recipe.image_credit IS 'เครดิตรูป {"site": "Pexels|Unsplash|Pixabay", "photographer": "...", "url": "ลิงก์หน้ารูป"}';
