package com.food.backend.service.account;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** ตรวจชนิดรูปจาก magic bytes ของไฟล์จริง (ไม่เชื่อนามสกุล/content-type อย่างเดียว) */
public final class AvatarImage {

    public static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private AvatarImage() {
    }

    /** ชนิดจริงจากหัวไฟล์: image/jpeg | image/png | image/webp, หรือ empty ถ้าไม่ใช่ 3 ชนิดนี้ */
    public static Optional<String> detect(byte[] bytes) {
        if (startsWith(bytes, JPEG)) return Optional.of("image/jpeg");
        if (startsWith(bytes, PNG)) return Optional.of("image/png");
        if (bytes != null && bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }

    /** content-type จาก browser → รูปแบบมาตรฐาน (image/jpg → image/jpeg, ตัดพารามิเตอร์) */
    public static String normalizeType(String contentType) {
        if (contentType == null) return "";
        String t = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return t.equals("image/jpg") || t.equals("image/pjpeg") ? "image/jpeg" : t;
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes == null || bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) return false;
        }
        return true;
    }
}
