package com.food.backend.service.auth;

import com.food.backend.api.auth.dto.LoginRequest;
import com.food.backend.api.auth.dto.RegisterRequest;
import com.food.backend.api.auth.dto.TokenResponse;
import com.food.backend.domain.user.User;
import com.food.backend.exception.EmailAlreadyExistsException;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.repository.UserRepository;
import com.food.backend.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * register / login / refresh / logout. login key = email. access token = JWT (stateless),
 * refresh token = opaque + rotate ทุกครั้ง (ดู {@link RefreshTokenService}).
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder,
                       JwtService jwtService, RefreshTokenService refreshTokenService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public TokenResponse register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase();
        if (users.findByEmail(email).isPresent()) {
            throw new EmailAlreadyExistsException(email);
        }
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        if (req.displayName() != null && !req.displayName().isBlank()) {
            user.setDisplayName(req.displayName().trim());
        }
        users.save(user);
        return issueTokens(user.getId(), user.getEmail());
    }

    @Transactional
    public TokenResponse login(LoginRequest req) {
        User user = users.findByEmail(req.email().trim().toLowerCase())
                .orElseThrow(InvalidCredentialsException::new);
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return issueTokens(user.getId(), user.getEmail());
    }

    @Transactional
    public TokenResponse refresh(String refreshToken) {
        UUID userId = refreshTokenService.rotate(refreshToken);
        String email = users.findById(userId)
                .orElseThrow(InvalidCredentialsException::new)
                .getEmail();
        return issueTokens(userId, email);
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    private TokenResponse issueTokens(UUID userId, String email) {
        String access = jwtService.generateAccessToken(userId, email);
        String refresh = refreshTokenService.issue(userId);
        return TokenResponse.bearer(access, refresh, jwtService.getAccessTokenTtlSeconds());
    }
}
