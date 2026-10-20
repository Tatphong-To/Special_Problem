package com.food.backend.service.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.support.AdminFixtures;
import com.food.backend.support.AdminFixtures.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;

/** ตั้งแอดมินคนแรกด้วย app.admin.grant: ต้องเป็น username ที่มีอยู่, ไม่ถูกระงับ, บันทึก audit log (admin_id = null) */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminBootstrapRunnerTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired AdminBootstrapRunner runner;

    private AdminFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmBoot");
    }

    @AfterEach
    void cleanup() {
        fx.cleanup();
    }

    @Test
    void grantsExistingUsernameCaseInsensitiveAndAudits() throws Exception {
        Session s = fx.user();
        assertThat(runner.grant(s.username().toUpperCase())).isTrue();
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, s.id())).isEqualTo("ADMIN");
        var log = jdbc.queryForMap("""
                SELECT admin_id, action, before->>'role' AS b, after->>'role' AS a, reason FROM admin_audit_log
                WHERE target_type = 'USER' AND target_id = ?""", s.id().toString());
        assertThat(log.get("admin_id")).isNull();
        assertThat(log.get("action")).isEqualTo("USER_ROLE_CHANGE");
        assertThat(log.get("b")).isEqualTo("USER");
        assertThat(log.get("a")).isEqualTo("ADMIN");
        assertThat((String) log.get("reason")).contains("app.admin.grant");

        // ซ้ำ = สำเร็จเฉย ๆ ไม่บันทึกซ้ำ
        assertThat(runner.grant(s.username())).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_log WHERE target_id = ?", Long.class,
                s.id().toString())).isEqualTo(1);
    }

    @Test
    void unknownOrSuspendedUsernameFails() throws Exception {
        assertThat(runner.grant("NoSuchUser" + System.nanoTime() % 100000)).isFalse();
        Session s = fx.user();
        jdbc.update("UPDATE users SET suspended_at = now() WHERE id = ?", s.id());
        assertThat(runner.grant(s.username())).isFalse();
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, s.id())).isEqualTo("USER");
    }

    @Test
    void requestedOnlyWithNonEmptyArgument() {
        assertThat(AdminBootstrapRunner.requested(new String[]{"--app.admin.grant=natcha"})).isTrue();
        assertThat(AdminBootstrapRunner.requested(new String[]{"--app.admin.grant="})).isFalse();
        assertThat(AdminBootstrapRunner.requested(new String[]{"--server.port=8082"})).isFalse();
    }
}
