package com.food.backend.service.auth;

import com.food.backend.config.JwtProperties;
import com.food.backend.domain.user.RefreshToken;
import com.food.backend.exception.InvalidRefreshTokenException;
import com.food.backend.repository.RefreshTokenRepository;
import com.food.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * Refresh token = opaque random string (ไม่ใช่ JWT). เก็บเฉพาะ SHA-256 hash ในตาราง
 * `refresh_tokens` พร้อม expiry + revoked flag. rotate = revoke ตัวเก่า + ออกตัวใหม่ทุกครั้งที่ใช้.
 * rememberMe (V6) = อายุ jwt.refresh-token-ttl-remember แทน jwt.refresh-token-ttl และติดไปทุกรอบ rotate.
 */
@Service
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final long ttlSeconds;
    private final long rememberTtlSeconds;

    public RefreshTokenService(RefreshTokenRepository refreshTokens, UserRepository users, JwtProperties props) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.ttlSeconds = props.refreshTokenTtl();
        this.rememberTtlSeconds = props.refreshTokenTtlRemember();
    }

    /** ผลของ rotate: ใคร + ออกแบบ "จำฉัน" หรือไม่ (ตัวใหม่ต้องอายุแบบเดียวกัน) */
    public record Rotated(UUID userId, boolean rememberMe) {
    }

    /** ออก refresh token ใหม่ให้ user แล้วคืน "ค่าดิบ" (ค่าที่ hash แล้วเท่านั้นที่ลง DB). */
    @Transactional
    public String issue(UUID userId, boolean rememberMe) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String rawToken = URL_ENCODER.encodeToString(raw);

        RefreshToken entity = new RefreshToken();
        entity.setUser(users.getReferenceById(userId));
        entity.setTokenHash(TokenHashing.sha256(rawToken));
        entity.setExpiresAt(OffsetDateTime.now().plusSeconds(rememberMe ? rememberTtlSeconds : ttlSeconds));
        entity.setRevoked(false);
        entity.setRememberMe(rememberMe);
        refreshTokens.save(entity);
        return rawToken;
    }

    /** ตรวจ token ดิบ, revoke ตัวเก่า, คืน userId + rememberMe เพื่อออก access + refresh ใหม่. */
    @Transactional
    public Rotated rotate(String rawToken) {
        RefreshToken row = validAndActive(rawToken);
        row.setRevoked(true);
        return new Rotated(row.getUser().getId(), row.isRememberMe());
    }

    /** logout — revoke token (idempotent: ไม่พบ/ไม่ active ก็เงียบ). */
    @Transactional
    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHash(TokenHashing.sha256(rawToken)).ifPresent(t -> t.setRevoked(true));
    }

    private RefreshToken validAndActive(String rawToken) {
        RefreshToken row = refreshTokens.findByTokenHash(TokenHashing.sha256(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);
        if (row.isRevoked() || row.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new InvalidRefreshTokenException();
        }
        return row;
    }
}
