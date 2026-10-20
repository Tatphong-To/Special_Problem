package com.food.backend.service.auth;

import com.food.backend.api.auth.dto.LoginRequest;
import com.food.backend.api.auth.dto.RegisterRequest;
import com.food.backend.api.auth.dto.TokenResponse;
import com.food.backend.domain.user.User;
import com.food.backend.exception.AccountSuspendedException;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.exception.InvalidRefreshTokenException;
import com.food.backend.exception.DuplicateAccountException;
import com.food.backend.repository.UserRepository;
import com.food.backend.security.JwtService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * register / login / refresh / logout. login key = username (ไม่สนตัวพิมพ์; มี "@" ลอง email ด้วย — V4). access token = JWT (stateless),
 * refresh token = opaque + rotate ทุกครั้ง (ดู {@link RefreshTokenService}).
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder,
                       JwtService jwtService, RefreshTokenService refreshTokenService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-not-a-real-password");
    }

    @Transactional
    public TokenResponse register(RegisterRequest req) {
        String username = req.username(); // trim แล้วใน RegisterRequest
        String email = req.email();       // trim + lower-case แล้วใน RegisterRequest
        Map<String, String> taken = new LinkedHashMap<>();
        if (users.existsByUsernameIgnoreCase(username)) {
            taken.put("username", DuplicateAccountException.USERNAME_TAKEN);
        }
        if (users.existsByEmailIgnoreCase(email)) {
            taken.put("email", DuplicateAccountException.EMAIL_TAKEN);
        }
        if (!taken.isEmpty()) {
            throw new DuplicateAccountException(taken);
        }
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        try {
            // flush ทันที: สมัครพร้อมกัน 2 คนจะชน unique index lower(username)/lower(email) ตรงนี้ → 409 แทน 500
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateAccountException(duplicateFieldOf(e));
        }
        return issueTokens(user, req.rememberMe());
    }

    @Transactional
    public TokenResponse login(LoginRequest req) {
        String id = req.username(); // trim แล้วใน LoginRequest
        Optional<User> user = users.findByUsernameIgnoreCase(id)
                .or(() -> id.contains("@") ? users.findFirstByEmailIgnoreCase(id) : Optional.empty());
        // ไม่พบ user ก็ยังเทียบ BCrypt กับ hash หลอก → เวลาตอบใกล้กัน เดาไม่ได้ว่า username มีในระบบไหม
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean ok = passwordEncoder.matches(req.password(), hash);
        if (user.isEmpty() || !ok) {
            throw new InvalidCredentialsException();
        }
        // V19: ระงับแล้ว login ไม่ได้ — บอกเฉพาะเมื่อรหัสผ่านถูก (ไม่เปิดเผยสถานะบัญชีให้คนที่ไม่รู้รหัสผ่าน)
        if (user.get().getSuspendedAt() != null) {
            throw new AccountSuspendedException();
        }
        return issueTokens(user.get(), req.rememberMe());
    }

    @Transactional
    public TokenResponse refresh(String refreshToken) {
        RefreshTokenService.Rotated rotated = refreshTokenService.rotate(refreshToken);
        User user = users.findById(rotated.userId()).orElseThrow(InvalidCredentialsException::new);
        // ระงับแล้ว refresh token ถูก revoke หมดอยู่แล้ว — กันซ้ำเผื่อ token ที่ออกระหว่างกดระงับ
        if (user.getSuspendedAt() != null) {
            throw new InvalidRefreshTokenException();
        }
        return issueTokens(user, rotated.rememberMe());
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    /** แยกช่องที่ชนจากชื่อ unique index (V4 ux_users_username_lower, V8 ux_users_email_lower, V1 users_email_key) */
    private static Map<String, String> duplicateFieldOf(DataIntegrityViolationException e) {
        String msg = String.valueOf(e.getMostSpecificCause().getMessage());
        if (msg.contains("email")) {
            return Map.of("email", DuplicateAccountException.EMAIL_TAKEN);
        }
        return Map.of("username", DuplicateAccountException.USERNAME_TAKEN);
    }

    private TokenResponse issueTokens(User user, boolean rememberMe) {
        String access = jwtService.generateAccessToken(user.getId(), user.getEmail());
        String refresh = refreshTokenService.issue(user.getId(), rememberMe);
        var info = new TokenResponse.UserInfo(user.getId(), user.getUsername(), user.getEmail(), user.getDisplayName(),
                user.getAvatarUrl(), user.getRole());
        return TokenResponse.bearer(access, refresh, jwtService.getAccessTokenTtlSeconds(), info);
    }
}
