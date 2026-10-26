package com.food.backend.service.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.api.auth.validation.CredentialRules;
import com.food.backend.security.UserAccessService;
import com.food.backend.support.AdminFixtures;
import com.food.backend.support.AdminFixtures.Session;
import com.food.backend.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** สร้าง/ลบบัญชีผู้ประเมินด้วย app.reviewer.create / app.reviewer.delete — ลบได้เฉพาะ REVIEWER, บันทึก audit log */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class ReviewerAccountRunnerTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired ReviewerAccountRunner runner;

    private AdminFixtures fx;
    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fx = new AdminFixtures(mvc, json, jdbc, access, "RevRun");
    }

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);
        fx.cleanup();
    }

    private String name() {
        String u = "RevRun" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        return u;
    }

    @Test
    void createsReviewerThatCanLogInAndReadButNotWrite() throws Exception {
        String u = name();
        var c = runner.create(u).orElseThrow();
        assertThat(c.username()).isEqualTo(u);
        assertThat(CredentialRules.passwordProblem(c.password())).isNull();
        var row = jdbc.queryForMap("SELECT id::text AS id, role, email, password_hash FROM users WHERE username = ?", u);
        assertThat(row.get("role")).isEqualTo("REVIEWER");
        assertThat(row.get("email")).isEqualTo(u.toLowerCase() + "@example.com");
        assertThat((String) row.get("password_hash")).doesNotContain(c.password());
        var audit = jdbc.queryForMap("SELECT admin_id, action, after->>'role' AS r FROM admin_audit_log WHERE target_id = ?", row.get("id"));
        assertThat(audit).containsEntry("admin_id", null).containsEntry("action", "USER_CREATE").containsEntry("r", "REVIEWER");

        var login = fx.call(post("/api/auth/login"), null, Map.of("username", u, "password", c.password()), 200);
        String token = login.get("accessToken").asText();
        assertThat(fx.call(get("/api/admin/me"), token, null, 200).get("role").asText()).isEqualTo("REVIEWER");
        fx.call(post("/api/admin/settings/reset"), token, Map.of("keys", List.of(), "reason", "x"), 403);

        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        runner.out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        runner.print(c);
        runner.out = System.out;
        assertThat(buf.toString(StandardCharsets.UTF_8)).contains("username: " + u).contains("password: " + c.password());
    }

    @Test
    void createRefusesDuplicateOrInvalidUsername() throws Exception {
        Session existing = fx.user();
        assertThat(runner.create(existing.username())).isEmpty();
        assertThat(runner.create("ab")).isEmpty();
        assertThat(runner.create("ผู้ประเมิน")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, existing.id())).isEqualTo("USER");
    }

    @Test
    void deletesOnlyReviewerAccounts() throws Exception {
        String u = name();
        String id = jdbc.queryForObject("SELECT id::text FROM users WHERE username = ?", String.class,
                runner.create(u).orElseThrow().username());
        assertThat(runner.delete(u.toUpperCase())).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE username = ?", Long.class, u)).isZero();
        assertThat(jdbc.queryForObject("SELECT before->>'username' FROM admin_audit_log WHERE action = 'USER_DELETE' AND target_id = ?",
                String.class, id)).isEqualTo(u);

        Session user = fx.user();
        Session admin = fx.admin();
        assertThat(runner.delete(user.username())).isFalse();
        assertThat(runner.delete(admin.username())).isFalse();
        assertThat(runner.delete("NoSuchUser" + System.nanoTime() % 100000)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id IN (?, ?)", Long.class, user.id(), admin.id())).isEqualTo(2);
        jdbc.update("DELETE FROM admin_audit_log WHERE target_id = ?", id);
    }

    @Test
    void passwordsFollowTheRuleAndVary() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            String p = ReviewerAccountRunner.password();
            assertThat(CredentialRules.passwordProblem(p)).as(p).isNull();
            assertThat(p).doesNotContain("$").doesNotContain("`").doesNotContain("l").doesNotContain("I").doesNotContain("O");
            seen.add(p);
        }
        assertThat(seen).hasSizeGreaterThan(490);
    }

    @Test
    void requestedOnlyWithNonEmptyArgument() {
        assertThat(ReviewerAccountRunner.requested(new String[]{"--app.reviewer.create=expert01"})).isTrue();
        assertThat(ReviewerAccountRunner.requested(new String[]{"--app.reviewer.delete=expert01"})).isTrue();
        assertThat(ReviewerAccountRunner.requested(new String[]{"--app.reviewer.create="})).isFalse();
        assertThat(ReviewerAccountRunner.requested(new String[]{"--server.port=8082"})).isFalse();
    }
}
