package com.food.backend.api.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.security.UserAccessService;
import com.food.backend.service.admin.AppSettings;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.recipe.RecipeOverrides;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** GET /api/admin/audit: บันทึกครบทุกการแก้ (ผู้ใช้ / เมนู / ค่าตั้ง) + ค่าก่อน/หลัง + เหตุผล, กรองแอดมิน / ประเภท / การกระทำ / วันที่ */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AdminAuditTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccessService access;
    @Autowired RecipeOverrides overrides;
    @Autowired AppSettings settings;
    @Autowired MenuIndex index;

    private AdminFixtures fx;
    private Session admin;
    private Session other;
    private UUID menu;

    @BeforeEach
    void setUp() throws Exception {
        fx = new AdminFixtures(mvc, json, jdbc, access, "AdmAud");
        admin = fx.admin();
        other = fx.admin();
        menu = index.menus().keySet().iterator().next();
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM recipe_override WHERE menu_id = ?", menu);
        jdbc.update("DELETE FROM app_setting WHERE key = ?", AppSettings.AI_GUEST);
        overrides.reload();
        settings.reload();
        fx.cleanup();
    }

    private JsonNode audit(String query) throws Exception {
        return fx.call(get("/api/admin/audit" + query), admin.access(), null, 200);
    }

    @Test
    void everyChangeIsLoggedAndFilterable() throws Exception {
        Session u = fx.user();
        fx.call(put("/api/admin/users/" + u.id() + "/role"), admin.access(), Map.of("role", "ADMIN", "reason", "ช่วยดูแล"), 200);
        fx.call(put("/api/admin/menus/" + menu + "/visibility"), admin.access(), Map.of("action", "hide", "reason", "รูปไม่ตรง"), 200);
        fx.call(put("/api/admin/settings"), other.access(), Map.of("values", Map.of(AppSettings.AI_GUEST, 9), "reason", "ทดลอง"), 200);

        JsonNode all = audit("?size=100");
        assertThat(all.get("total").asLong()).isGreaterThanOrEqualTo(3);
        JsonNode newest = all.at("/items/0");
        assertThat(newest.get("action").asText()).isEqualTo("SETTING_UPDATE");
        assertThat(newest.get("actionLabel").asText()).isEqualTo("แก้ค่าตั้ง");
        assertThat(newest.get("adminName").asText()).isEqualTo(other.username());
        assertThat(newest.at("/after/value").asInt()).isEqualTo(9);
        assertThat(newest.get("reason").asText()).isEqualTo("ทดลอง");

        JsonNode byAdmin = audit("?admin=" + admin.id());
        assertThat(byAdmin.get("items")).allMatch(e -> e.get("adminName").asText().equals(admin.username()));
        assertThat(byAdmin.get("total").asLong()).isEqualTo(2);

        JsonNode recipes = audit("?type=RECIPE&admin=" + admin.id());
        assertThat(recipes.get("total").asLong()).isEqualTo(1);
        JsonNode hide = recipes.at("/items/0");
        assertThat(hide.get("action").asText()).isEqualTo("RECIPE_HIDE");
        assertThat(hide.get("targetName").asText()).isNotBlank();
        assertThat(hide.at("/before/hidden").asBoolean()).isFalse();
        assertThat(hide.at("/after/hidden").asBoolean()).isTrue();
        assertThat(hide.get("reason").asText()).isEqualTo("รูปไม่ตรง");

        JsonNode roles = audit("?action=USER_ROLE_CHANGE&admin=" + admin.id());
        assertThat(roles.at("/items/0/targetName").asText()).isEqualTo(u.username());
        assertThat(roles.at("/items/0/before/role").asText()).isEqualTo("USER");
        assertThat(roles.at("/items/0/after/role").asText()).isEqualTo("ADMIN");

        // ช่วงวันที่ในอดีต = ไม่มีรายการของรอบนี้
        assertThat(audit("?from=2025-01-01&to=2025-01-31&admin=" + admin.id()).get("total").asLong()).isZero();
        // รายชื่อแอดมินในตัวกรอง + ป้ายการกระทำ / ประเภท
        assertThat(all.get("admins").toString()).contains(admin.username(), other.username());
        assertThat(all.at("/actions/RECIPE_HIDE").asText()).isEqualTo("ซ่อนเมนู");
        assertThat(all.at("/types/SETTING").asText()).isEqualTo("ค่าตั้ง");
        assertThat(all.toString()).doesNotContain("passwordHash", "password_hash", "@example.com");
    }

    @Test
    void invalidFiltersAre400() throws Exception {
        fx.call(get("/api/admin/audit?type=PASSWORD"), admin.access(), null, 400);
        fx.call(get("/api/admin/audit?action=DROP"), admin.access(), null, 400);
        fx.call(get("/api/admin/audit?admin=not-a-uuid"), admin.access(), null, 400);
        fx.call(get("/api/admin/audit?from=2025-02-02&to=2025-02-01"), admin.access(), null, 400);
        assertThat(audit("?admin=script").get("items")).allMatch(e -> e.get("adminId").isNull());
    }
}
