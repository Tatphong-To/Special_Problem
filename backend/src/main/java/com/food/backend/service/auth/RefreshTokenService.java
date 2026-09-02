package com.food.backend.service.auth;

import com.food.backend.config.JwtProperties;
import com.food.backend.domain.user.RefreshToken;
import com.food.backend.exception.InvalidRefreshTokenException;
import com.food.backend.repository.RefreshTokenRepository;
import com.food.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Refresh token = opaque random string (ไม่ใช่ JWT). เก็บเฉพาะ SHA-256 hash ในตาราง
 * `refresh_tokens` พร้อม expiry + revoked flag. rotate = revoke ตัวเก่า + ออกตัวใหม่ทุกครั้งที่ใช้.
 */
@Service
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final long ttlSeconds;

    public RefreshTokenService(RefreshTokenRepository refreshTokens, UserRepository users, JwtProperties props) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.ttlSeconds = props.refreshTokenTtl();
    }

    /** ออก refresh token ใหม่ให้ user แล้วคืน "ค่าดิบ" (ค่าที่ hash แล้วเท่านั้นที่ลง DB). */
    @Transactional
    public String issue(UUID userId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String rawToken = URL_ENCODER.encodeToString(raw);

        RefreshToken entity = new RefreshToken();
        entity.setUser(users.getReferenceById(userId));
        entity.setTokenHash(sha256(rawToken));
        entity.setExpiresAt(OffsetDateTime.now().plusSeconds(ttlSeconds));
        entity.setRevoked(false);
        refreshTokens.save(entity);
        return rawToken;
    }

    /** ตรวจ token ดิบ, revoke ตัวเก่า, คืน userId เพื่อออก access + refresh ใหม่. */
    @Transactional
    public UUID rotate(String rawToken) {
        RefreshToken row = validAndActive(rawToken);
        row.setRevoked(true);
        return row.getUser().getId();
    }

    /** logout — revoke token (idempotent: ไม่พบ/ไม่ active ก็เงียบ). */
    @Transactional
    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHash(sha256(rawToken)).ifPresent(t -> t.setRevoked(true));
    }

    private RefreshToken validAndActive(String rawToken) {
        RefreshToken row = refreshTokens.findByTokenHash(sha256(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);
        if (row.isRevoked() || row.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new InvalidRefreshTokenException();
        }
        return row;
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 มีเสมอใน JDK
        }
    }
}
