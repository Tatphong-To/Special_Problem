package com.food.backend.service.account;

import java.util.UUID;

/** ที่เก็บรูปโปรไฟล์ (Cloudinary) — แยกเป็น interface ให้เทสต์ mock ได้ */
public interface AvatarStorage {

    /** URL สำหรับแสดงผล (https) + public_id สำหรับลบ/ทับ */
    record StoredAvatar(String url, String publicId) {
    }

    boolean isConfigured();

    /**
     * อัปโหลด/ทับรูปของผู้ใช้คนนี้ (public_id ผูกกับ user id).
     *
     * @throws com.food.backend.exception.AvatarUploadFailedException ยังไม่ตั้งค่า หรือ Cloudinary ผิดพลาด
     */
    StoredAvatar upload(UUID userId, byte[] image);

    /** ลบรูป — ไม่สำเร็จแค่ log ไม่ throw */
    void delete(String publicId);
}
