package com.food.backend.exception;

/**
 * อัปโหลดรูปโปรไฟล์ไม่ได้ → 503. code: AVATAR_STORAGE_NOT_CONFIGURED (ยังไม่ตั้ง CLOUDINARY_URL)
 * หรือ AVATAR_UPLOAD_FAILED (Cloudinary ผิดพลาด). สาเหตุจริงถูก log ฝั่ง server แล้ว.
 */
public class AvatarUploadFailedException extends RuntimeException {

    public static final String NOT_CONFIGURED = "AVATAR_STORAGE_NOT_CONFIGURED";
    public static final String UPLOAD_FAILED = "AVATAR_UPLOAD_FAILED";

    private final String code;

    public AvatarUploadFailedException(String code) {
        super("อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่");
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
