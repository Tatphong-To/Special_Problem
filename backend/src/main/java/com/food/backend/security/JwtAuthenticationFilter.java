package com.food.backend.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * `Authorization: Bearer <access-jwt>` → validate (signature/expiry/type=access) →
 * set SecurityContext ด้วย {@link AuthPrincipal}. ไม่มี token / token เสีย = ปล่อยผ่านแบบ anonymous
 * (SecurityConfig entry point จะตอบ 401 เองถ้า endpoint ต้อง auth).
 *
 * ไม่ใส่ @Component โดยตั้งใจ — สร้างใน SecurityConfig เท่านั้น กัน Spring Boot auto-register
 * เป็น top-level servlet filter (จะรันก่อน SecurityContextHolderFilter แล้ว context ที่เซ็ตไว้หาย).
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                AuthPrincipal principal = jwtService.parseAccessToken(header.substring(7));
                var auth = new UsernamePasswordAuthenticationToken(principal, null, List.of());
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                // SS6: สร้าง context ใหม่แล้ว setContext — ไม่ใช้ getContext().setAuthentication()
                // (deferred context ทำให้ mutation หายก่อนถึง AuthorizationFilter)
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(auth);
                SecurityContextHolder.setContext(context);
            } catch (JwtException | IllegalArgumentException e) {
                // expired / tampered / malformed — ปล่อยเป็น anonymous, entry point ตอบ 401
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
