package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.support.AdminFixtures;
import com.food.backend.support.AdminFixtures.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * สิทธิ์ของ /api/admin/** (V19): ทุก endpoint ที่ map ไว้ (อ่านจาก RequestMappingHandlerMapping — endpoint ใหม่ถูกตรวจเอง)
 * ไม่ login → 401, ผู้ใช้ทั่วไป → 403; role / การระงับอ่านจาก DB ไม่ใช่ JWT; ระงับแล้ว login / refresh / token เดิมใช้ไม่ได้
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminAccessTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    private AdminFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmAcc");
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    record Endpoint(HttpMethod method, String path) {
    }

    /** ทุก endpoint ใต้ /api/admin — path variable แทนด้วยค่าตัวอย่าง */
    private List<Endpoint> adminEndpoints() {
        List<Endpoint> out = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api/admin")) continue;
                String path = pattern.replaceAll("\\{[^}]+}", "00000000-0000-0000-0000-000000000000");
                var methods = info.getMethodsCondition().getMethods();
                if (methods.isEmpty()) methods = java.util.Set.of(RequestMethod.GET);
                for (RequestMethod m : methods) out.add(new Endpoint(HttpMethod.valueOf(m.name()), path));
            }
        });
        return out;
    }

    @Test
    void everyAdminEndpointRejectsGuestAndRegularUser() throws Exception {
        List<Endpoint> endpoints = adminEndpoints();
        assertThat(endpoints).as("ต้องเจอ endpoint แอดมินอย่างน้อย /api/admin/me").isNotEmpty();
        Session user = fx.user();
        for (Endpoint e : endpoints) {
            fx.call(MockMvcRequestBuilders.request(e.method(), e.path()), null, null, 401);
            fx.call(MockMvcRequestBuilders.request(e.method(), e.path()), user.access(), null, 403);
        }
    }

    @Test
    void adminRoleIsReadFromDatabaseNotFromToken() throws Exception {
        Session s = fx.user();
        fx.call(get("/api/admin/me"), s.access(), null, 403);

        fx.setRole(s.id(), "ADMIN");                    // token เดิม (ออกตอนเป็น USER) ใช้ได้ทันที
        JsonNode me = fx.call(get("/api/admin/me"), s.access(), null, 200);
        assertThat(me.get("username").asText()).isEqualTo(s.username());
        assertThat(me.get("role").asText()).isEqualTo("ADMIN");
        assertThat(me.has("passwordHash")).isFalse();
        assertThat(me.has("email")).isFalse();

        fx.setRole(s.id(), "USER");                     // ลด role → 403 ทันที
        fx.call(get("/api/admin/me"), s.access(), null, 403);
    }

    @Test
    void loginAndRefreshReturnRole() throws Exception {
        Session s = fx.admin();
        JsonNode login = fx.call(post("/api/auth/login"), null,
                Map.of("username", s.username(), "password", AdminFixtures.PW, "rememberMe", false), 200);
        assertThat(login.at("/user/role").asText()).isEqualTo("ADMIN");
        JsonNode refreshed = fx.call(post("/api/auth/refresh"), null,
                Map.of("refreshToken", login.get("refreshToken").asText()), 200);
        assertThat(refreshed.at("/user/role").asText()).isEqualTo("ADMIN");
        assertThat(fx.call(get("/api/users/me"), s.access(), null, 200).get("role").asText()).isEqualTo("ADMIN");
    }

    @Test
    void suspendedAccountCannotLoginRefreshOrUseOldToken() throws Exception {
        Session s = fx.user();
        jdbc.update("UPDATE users SET suspended_at = now() WHERE id = ?", s.id());
        access.evict(s.id());

        fx.call(get("/api/users/me"), s.access(), null, 401);
        fx.call(post("/api/auth/refresh"), null, Map.of("refreshToken", s.refresh()), 401);
        JsonNode denied = fx.call(post("/api/auth/login"), null,
                Map.of("username", s.username(), "password", AdminFixtures.PW, "rememberMe", false), 403);
        assertThat(denied.get("error").asText()).isEqualTo("ACCOUNT_SUSPENDED");
        // รหัสผ่านผิด → ข้อความเดิม (ไม่บอกว่าบัญชีถูกระงับ)
        JsonNode wrong = fx.call(post("/api/auth/login"), null,
                Map.of("username", s.username(), "password", "Wrong123!x", "rememberMe", false), 401);
        assertThat(wrong.get("error").asText()).isEqualTo("INVALID_CREDENTIALS");
    }
}
