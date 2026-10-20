package com.food.backend.exception;

/**
 * เปลี่ยนรูปเมนูบน Cloudinary ไม่ได้ (หน้าแอดมิน) → 503. code: IMAGE_STORAGE_NOT_CONFIGURED (ยังไม่ตั้ง CLOUDINARY_URL)
 * หรือ IMAGE_STORAGE_FAILED (Cloudinary ผิดพลาด — สาเหตุจริง log ฝั่ง server)
 */
public class ImageStorageException extends RuntimeException {

    public static final String NOT_CONFIGURED = "IMAGE_STORAGE_NOT_CONFIGURED";
    public static final String FAILED = "IMAGE_STORAGE_FAILED";

    private final String code;

    public ImageStorageException(String code) {
        super(NOT_CONFIGURED.equals(code) ? "ยังไม่ได้ตั้งค่าที่เก็บรูป (CLOUDINARY_URL)" : "อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่อีกครั้ง");
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
