package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.cloudinary.*` — ที่เก็บรูปโปรไฟล์.
 *
 * @param url    CLOUDINARY_URL (cloudinary://key:secret@cloud) จาก .env เท่านั้น — ว่าง = ยังไม่ตั้งค่า (อัปโหลดตอบ 503)
 * @param folder โฟลเดอร์ใน Cloudinary
 * @param size   ด้านของรูปจัตุรัสที่ครอป (px)
 */
@ConfigurationProperties(prefix = "app.cloudinary")
public record CloudinaryProperties(String url, String folder, int size) {

    public boolean configured() {
        return url != null && !url.isBlank();
    }

    /** ห้ามมี API secret หลุดลง log */
    @Override
    public String toString() {
        return "CloudinaryProperties[url=" + (configured() ? "***" : "") + ", folder=" + folder + ", size=" + size + "]";
    }
}
