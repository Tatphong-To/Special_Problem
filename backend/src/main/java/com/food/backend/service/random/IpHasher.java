package com.food.backend.service.random;

import com.food.backend.config.RandomSpinProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * hash IP ก่อนเก็บลง random_spin_usage (subject_type = IP) — HMAC-SHA256 ด้วย ${IP_HASH_SECRET},
 * ไม่เก็บ IP ดิบ. IP มาจาก request.getRemoteAddr() เหมือน IpRateLimiter (ไม่เชื่อ X-Forwarded-For).
 */
@Component
public class IpHasher {

    private final byte[] secret;

    public IpHasher(RandomSpinProperties props) {
        this.secret = props.ipHashSecret().getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String ip) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(ip.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
