package com.food.backend.service.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 (hex) ของ token สุ่ม 256 bit (refresh token / reset token). ค่าสุ่มยาวพอจนไม่ต้องใช้ hash ช้าแบบ
 * BCrypt — และต้องค้นด้วย hash ได้ตรงๆ.
 */
public final class TokenHashing {

    private TokenHashing() {
    }

    public static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 มีเสมอใน JDK
        }
    }
}
