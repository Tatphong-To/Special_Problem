package com.food.backend.service.admin;

import java.util.UUID;

/**
 * ที่เก็บรูปเมนูของเรา (Cloudinary folder kinrai/recipes, public_id recipe_{id} — ชื่อเดียวกับสคริปต์ recipe_images).
 * แยกเป็น interface ให้เทสต์ mock ได้. API secret อยู่ฝั่ง backend เท่านั้น (อัปโหลดแบบ signed ผ่าน SDK)
 */
public interface RecipeImageStorage {

    /** secureUrl = URL ที่เก็บใน DB (เหมือน secure_url ของสคริปต์), publicId = kinrai/recipes/recipe_{id} */
    record Stored(String secureUrl, String publicId, String version) {
    }

    boolean isConfigured();

    /** public_id ของรูปเมนูนี้ (เต็ม รวม folder) */
    String publicId(UUID menuId);

    /**
     * เก็บรูปต้นทางไว้ก่อนอัปโหลดทับครั้งแรก: rename recipe_{id} → recipe_{id}_source.
     *
     * @return public_id ของสำเนา (ไว้ย้อนกลับ) — ไม่มีรูปต้นทางบน Cloudinary → null
     */
    String backupSource(UUID menuId);

    /**
     * อัปโหลดทับ recipe_{id}: ครอปกลาง 1:1 → ด้านยาวไม่เกิน 1200px → WebP q85 (เหมือนสคริปต์)
     *
     * @throws com.food.backend.exception.ImageStorageException ยังไม่ตั้งค่า / Cloudinary ผิดพลาด (503)
     */
    Stored upload(UUID menuId, byte[] image);

    /** ย้อนรูป: มีสำเนา → rename กลับเป็น recipe_{id}; ไม่มี (เดิมไม่มีรูป) → ลบ recipe_{id} */
    void restore(UUID menuId, String backupPublicId);
}
