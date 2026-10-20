package com.food.backend.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * เทสต์ระบบแอดมิน: สมัครบัญชีทดสอบ (prefix + 6 หลัก, อีเมล @example.com — ไม่นับในสถิติ) แล้วตั้ง role ใน DB ตรง ๆ.
 * {@link #cleanup()} ใน @AfterEach ลบบัญชี + audit log ที่สร้าง (TestUsers) และของค้างจากรอบก่อน (sweep).
 */
public final class AdminFixtures {

    public static final String PW = "Ab1234!56";

    public record Session(String username, UUID id, String access, String refresh) {
    }

    private final MockMvc mvc;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final UserAccessService access;
    private final String prefix;
    private final List<String> created = new ArrayList<>();

    public AdminFixtures(MockMvc mvc, ObjectMapper json, JdbcTemplate jdbc, UserAccessService access, String prefix) {
        this.mvc = mvc;
        this.json = json;
        this.jdbc = jdbc;
        this.access = access;
        this.prefix = prefix;
    }

    public Session user() throws Exception {
        return register("example.com");
    }

    /** domain = example.com (ไม่นับในสถิติ) หรือ example.org (นับ — ใช้ตรวจว่าสถิติเปลี่ยน) */
    public Session register(String domain) throws Exception {
        String u = prefix + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@" + domain, "password", PW, "confirmPassword", PW), 201);
        UUID id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u);
        return new Session(u, id, res.get("accessToken").asText(), res.get("refreshToken").asText());
    }

    public Session admin() throws Exception {
        Session s = user();
        setRole(s.id(), "ADMIN");
        return s;
    }

    public void setRole(UUID id, String role) {
        jdbc.update("UPDATE users SET role = ? WHERE id = ?", role, id);
        access.evict(id);
    }

    public JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    public void cleanup() {
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, prefix);
    }
}
