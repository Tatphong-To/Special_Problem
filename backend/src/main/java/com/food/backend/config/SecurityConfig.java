package com.food.backend.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.exception.ErrorResponse;
import com.food.backend.security.JwtAuthenticationFilter;
import com.food.backend.security.JwtService;
import com.food.backend.security.UserAccessService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private final JwtService jwtService;
    private final UserAccessService userAccess;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtService jwtService, UserAccessService userAccess, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.userAccess = userAccess;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        // Swagger / OpenAPI (เปิดตลอด)
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Browse / Search API — public read-only (Phase 5.6)
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/api/recipes/**", "/api/ingredients/**", "/api/tags", "/api/categories/**",
                                "/api/allergens", "/api/food-preferences/options").permitAll()
                        // สุ่มเมนู — guest ใช้ได้ (นับโควตาด้วย cookie kr_anon); มี JWT → นับเป็นบัญชี
                        .requestMatchers("/api/recommend/random/**").permitAll()
                        .requestMatchers("/api/recommend/ai/**").permitAll()
                        // /error ต้อง permit ไม่งั้น error dispatch (404/500) ทุกอันบน path ที่ต้อง auth
                        // จะกลายเป็น 401 บัง status จริง
                        .requestMatchers("/error").permitAll()
                        // ระบบแอดมิน (V19): role อ่านจาก DB ทุกคำขอ (JwtAuthenticationFilter) — ไม่ login 401, ผู้ใช้ทั่วไป 403.
                        // REVIEWER (V22) อ่านได้อย่างเดียว: GET ผ่าน, คำขอแก้ไขทุกแบบ (PUT/POST/PATCH/DELETE) ตอบ 403 — ลำดับสำคัญ (GET ก่อน)
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/admin/**").hasAnyRole("ADMIN", "REVIEWER")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(jsonEntryPoint())
                        .accessDeniedHandler(jsonAccessDeniedHandler())
                )
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, userAccess), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    private AuthenticationEntryPoint jsonEntryPoint() {
        return (request, response, e) ->
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED,
                        ErrorResponse.of("UNAUTHORIZED", "authentication required"));
    }

    private AccessDeniedHandler jsonAccessDeniedHandler() {
        return (request, response, e) ->
                writeError(response, HttpServletResponse.SC_FORBIDDEN,
                        ErrorResponse.of("FORBIDDEN", "insufficient permissions"));
    }

    private void writeError(HttpServletResponse response, int status, ErrorResponse body) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), body);
    }
}
