package com.food.backend.api.profile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** GET/PATCH /api/profile/me — BMI มาจาก AnalysisRules.bmi ตัวเดียวกับ GET /api/users/me และผลวิเคราะห์. ผู้ใช้ "Prfl" ลบหลังเทสต์ */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class ProfileControllerTest {

    private static final String PW = "Ab1234!56";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private final List<String> created = new ArrayList<>();

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, "Prfl");
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private String register() throws Exception {
        String u = "Prfl" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        return call(post("/api/auth/register"), null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201)
                .get("accessToken").asText();
    }

    @Test
    void bmi_sameAsAccountAndAnalysisRules() throws Exception {
        String tok = register();
        call(get("/api/profile/me"), null, null, 401);
        assertThat(call(get("/api/profile/me"), tok, null, 200).get("bmi").isNull()).isTrue();   // ยังไม่มีน้ำหนัก/ส่วนสูง

        // 73.8 กก. @ 200 ซม. = 18.45 → ปัด HALF_UP 18.5 → "ปกติ" (เกณฑ์เก่าปัด 2 ขั้น/คนละชุดป้าย — ต้องไม่ใช้แล้ว)
        for (Object[] c : new Object[][]{{73.8, "18.5", "ปกติ", "good"}, {100, "25.0", "อ้วนระดับ 1", "bad"}, {92, "23.0", "น้ำหนักเกิน", "warn"}}) {
            JsonNode p = call(patch("/api/profile/me"), tok, Map.of("weightKg", c[0], "heightCm", 200), 200).get("bmi");
            JsonNode a = call(get("/api/users/me"), tok, null, 200).get("bmi");
            assertThat(p.get("value").decimalValue()).isEqualByComparingTo((String) c[1]);
            assertThat(p.get("category").asText()).isEqualTo(c[2]);
            assertThat(p.get("tone").asText()).isEqualTo(c[3]);
            assertThat(p).isEqualTo(a);
        }
    }
}
