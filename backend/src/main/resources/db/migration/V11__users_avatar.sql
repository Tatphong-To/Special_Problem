-- รูปโปรไฟล์ผ่าน Cloudinary: เก็บ URL ที่แสดงผล (https) + public_id ไว้ลบ/ทับรูปเดิม. ยังไม่มีรูป = NULL ทั้งคู่
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS avatar_url       VARCHAR(500),
    ADD COLUMN IF NOT EXISTS avatar_public_id VARCHAR(255);
