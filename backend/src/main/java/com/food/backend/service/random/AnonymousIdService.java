package com.food.backend.service.random;

import com.food.backend.config.RandomSpinProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Anonymous ID ของ guest สำหรับนับโควตาสุ่มเมนูเท่านั้น (ไม่ผูกกับ preference/ข้อมูลอื่น).
 * cookie {@code kr_anon} = {@code <uuid>.<base64url(HMAC-SHA256(secret, uuid))>} — HttpOnly, SameSite=Lax,
 * Secure เมื่อเป็น HTTPS, อายุ 1 ปี. ไม่มี cookie / signature ไม่ถูก → สร้าง ID ใหม่ (การปลอมจึงไม่ได้โควตาเพิ่ม
 * เพราะ ID ใหม่ยังติดเพดานต่อ IP).
 */
@Service
public class AnonymousIdService {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final RandomSpinProperties props;
    private final byte[] secret;

    public AnonymousIdService(RandomSpinProperties props) {
        this.props = props;
        this.secret = props.anonIdSecret().getBytes(StandardCharsets.UTF_8);
    }

    /** ID จาก cookie ที่ signature ถูกต้อง หรือสร้างใหม่ + ตั้ง cookie ใน response */
    public String resolve(HttpServletRequest request, HttpServletResponse response) {
        return readValid(request).orElseGet(() -> {
            String id = UUID.randomUUID().toString();
            ResponseCookie cookie = ResponseCookie.from(props.anonCookieName(), sign(id))
                    .httpOnly(true)
                    .secure(request.isSecure())
                    .sameSite("Lax")
                    .path("/")
                    .maxAge(Duration.ofDays(props.anonCookieMaxAgeDays()))
                    .build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
            return id;
        });
    }

    Optional<String> readValid(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie c : cookies) {
            if (props.anonCookieName().equals(c.getName())) {
                return verify(c.getValue());
            }
        }
        return Optional.empty();
    }

    /**
     * key ที่เก็บใน random_spin_history.anon_key — HMAC hex ของ ID (ไม่เก็บ ID ดิบซึ่งอยู่ใน cookie;
     * DB รั่วก็สวมรอยเป็น guest คนนั้นไม่ได้). ใช้ prefix แยกจาก signature ของ cookie
     */
    public String hashKey(String id) {
        return java.util.HexFormat.of().formatHex(hmac("history:" + id));
    }

    String sign(String id) {
        return id + "." + B64.encodeToString(hmac(id));
    }

    /** คืน ID ถ้า value อยู่ในรูป uuid.signature และ signature ตรง (เทียบแบบ constant-time) */
    Optional<String> verify(String value) {
        if (value == null) {
            return Optional.empty();
        }
        int dot = value.lastIndexOf('.');
        if (dot <= 0) {
            return Optional.empty();
        }
        String id = value.substring(0, dot);
        try {
            UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        byte[] expected = B64.encode(hmac(id));
        byte[] actual = value.substring(dot + 1).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual) ? Optional.of(id) : Optional.empty();
    }

    private byte[] hmac(String id) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(id.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e); // HmacSHA256 มีเสมอใน JDK
        }
    }
}
