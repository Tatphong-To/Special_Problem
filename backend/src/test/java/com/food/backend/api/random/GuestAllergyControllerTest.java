package com.food.backend.api.random;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.service.random.AnonymousIdService;
import com.food.backend.service.random.IpHasher;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.support.TestUsers;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * อาหารที่แพ้ใน body ของคำขอสุ่มเมนู / แชต AI: guest ใช้ค่าที่ส่งมา (ตรวจแบบ PATCH /me, ไม่บันทึก), login ใช้ค่าใน DB เสมอ.
 * guest แต่ละคำขอใช้ IP สุ่มของเทสต์นี้ (ไม่ชนเพดาน IP) — ลบตัวนับ/ประวัติ guest และผู้ใช้ "Galg" หลังแต่ละเทสต์
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class GuestAllergyControllerTest {

    private static final String PW = "Ab1234!56";
    private static final Map<String, Object> SHRIMP_CORIANDER = Map.of("keys", List.of("shrimp"), "custom", List.of("ผักชี"));
    /** สระที่มีในแทบทุกเมนู → ถ้ากรองจริง ไม่เหลือเมนูให้สุ่ม */
    private static final Map<String, Object> EVERYTHING = Map.of("keys", List.of(), "custom", List.of("า", "ั", "ิ", "่", "้", "ไ", "เ", "อ"));

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AllergyService allergies;
    @Autowired AnonymousIdService anonIds;
    @Autowired IpHasher ipHasher;

    @MockitoBean LlmClient llm;

    private final List<String> created = new ArrayList<>();
    private final Set<String> anon = new HashSet<>();
    private final String ip = "10.91." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(1, 255);

    @BeforeEach
    void llmPicksFirst() {
        when(llm.model()).thenReturn("mock");
        when(llm.completeJson(anyString(), anyString(), anyString(), any())).thenAnswer(inv -> {
            JsonNode p = json.readTree((String) inv.getArgument(1));
            if (p.has("เมนูที่เลือกแล้ว")) return "{\"reply\":\"แนะนำเมนูให้แล้วนะ\"}";
            int count = p.get("จำนวนที่ต้องเลือก").asInt();
            List<Integer> ids = new ArrayList<>();
            for (int i = 1; ids.size() < count && i <= p.get("ตัวเลือก").size(); i++) ids.add(i);
            return json.writeValueAsString(Map.of("offTopic", false, "recipeIds", ids, "reply", "ลองดูนะ น่าจะถูกใจ"));
        });
    }

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);
        TestUsers.sweep(jdbc, "Galg");
        String ipKey = ipHasher.hash(ip);
        for (String a : anon) {
            jdbc.update("DELETE FROM random_spin_usage WHERE subject_type = 'GUEST' AND subject_key = ?", a);
            jdbc.update("DELETE FROM ai_chat_usage WHERE subject_type = 'GUEST' AND subject_key = ?", a);
            jdbc.update("DELETE FROM random_spin_history WHERE anon_key = ?", anonIds.hashKey(a));
            jdbc.update("DELETE FROM ai_recommend_history WHERE anon_key = ?", anonIds.hashKey(a));
        }
        jdbc.update("DELETE FROM random_spin_usage WHERE subject_type = 'IP' AND subject_key = ?", ipKey);
        jdbc.update("DELETE FROM ai_chat_usage WHERE subject_type = 'IP' AND subject_key = ?", ipKey);
    }

    // ---------------- helpers ----------------

    record Session(String access, UUID userId) {
    }

    private Session register() throws Exception {
        String u = "Galg" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        JsonNode res = call(post("/api/auth/register"), null, null,
                Map.of("username", u, "email", u.toLowerCase() + "@example.com", "password", PW, "confirmPassword", PW), 201);
        return new Session(res.get("accessToken").asText(), jdbc.queryForObject("SELECT id FROM users WHERE username = ?", UUID.class, u));
    }

    private Cookie lastCookie;

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Cookie cookie, Object body, int status) throws Exception {
        req.with(r -> { r.setRemoteAddr(ip); return r; });
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (cookie != null) req.cookie(cookie);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        Cookie c = r.getResponse().getCookie("kr_anon");
        if (c != null) {
            lastCookie = c;
            anon.add(c.getValue().split("\\.")[0]);
        }
        return content.isEmpty() ? null : json.readTree(content);
    }

    private Set<UUID> blocked(Map<String, Object> a) {
        @SuppressWarnings("unchecked")
        var v = allergies.validate((List<String>) a.get("keys"), (List<String>) a.get("custom"));
        return allergies.blockedMenus(v);
    }

    // ---------------- สุ่มเมนู ----------------

    @Test
    void guestSpin_filtersAllergiesFromBody() throws Exception {
        Set<UUID> blocked = blocked(SHRIMP_CORIANDER);
        assertThat(blocked).isNotEmpty();
        for (int i = 0; i < 6; i++) {                     // guest ใหม่ทุกครั้ง (โควตา guest = 1 ต่อวัน)
            JsonNode r = call(post("/api/recommend/random/spin"), null, null,
                    Map.of("preferences", List.of("noodle", "soup_curry"), "allergies", SHRIMP_CORIANDER), 200);
            assertThat(blocked).doesNotContain(UUID.fromString(r.get("recipe").get("id").asText()));
        }
        // แพ้ทุกอย่าง → ไม่มีเมนูให้สุ่ม (ยืนยันว่ากรองจริง)
        call(post("/api/recommend/random/spin"), null, null, Map.of("preferences", List.of("noodle"), "allergies", EVERYTHING), 503);
    }

    @Test
    void guestSpin_invalidAllergies_is400_andQuotaKept() throws Exception {
        call(get("/api/recommend/random/quota"), null, null, null, 200);
        Cookie me = lastCookie;
        JsonNode err = call(post("/api/recommend/random/spin"), null, me,
                Map.of("preferences", List.of("noodle"), "allergies", Map.of("keys", List.of("not-a-key"), "custom", List.of())), 400);
        assertThat(err.get("fieldErrors").get("allergies").asText()).contains("ไม่รู้จักอาหารที่แพ้");
        JsonNode tooLong = call(post("/api/recommend/random/spin"), null, me,
                Map.of("preferences", List.of("noodle"), "allergies", Map.of("keys", List.of(), "custom", List.of("ก".repeat(31)))), 400);
        assertThat(tooLong.get("fieldErrors").get("allergies").asText()).contains("30");
        assertThat(call(get("/api/recommend/random/quota"), null, me, null, 200).get("remaining").asInt()).isEqualTo(1);
    }

    @Test
    void loginSpin_ignoresBodyAllergies_usesDb() throws Exception {
        Session s = register();
        // DB ไม่มีอาหารที่แพ้ + body ปลอม "แพ้ทุกอย่าง" → ยังสุ่มได้
        call(post("/api/recommend/random/spin"), s.access(), null, Map.of("allergies", EVERYTHING), 200);
        // DB แพ้กุ้ง + body ว่าง → ยังตัดกุ้ง
        jdbc.update("UPDATE users SET allergies = '{\"keys\":[\"shrimp\"],\"custom\":[]}'::jsonb WHERE id = ?", s.userId());
        Set<UUID> shrimp = allergies.blockedMenus(s.userId());
        for (int i = 0; i < 4; i++) {
            JsonNode r = call(post("/api/recommend/random/spin"), s.access(), null,
                    Map.of("allergies", Map.of("keys", List.of(), "custom", List.of())), 200);
            assertThat(shrimp).doesNotContain(UUID.fromString(r.get("recipe").get("id").asText()));
        }
    }

    @Test
    void banner_postBody_guestFiltersAllergies_loginUsesDb() throws Exception {
        Set<UUID> blocked = blocked(SHRIMP_CORIANDER);
        JsonNode g = call(post("/api/recommend/random/banner"), null, null,
                Map.of("preferences", List.of("noodle", "soup_curry"), "allergies", SHRIMP_CORIANDER), 200);
        assertThat(g).isNotEmpty();
        g.forEach(b -> assertThat(blocked).doesNotContain(UUID.fromString(b.get("id").asText())));
        // ถ้าไม่ส่งอาหารที่แพ้ แบนเนอร์เดียวกันมีเมนูที่ถูกตัด (ยืนยันว่ากรองจริง)
        boolean anyBlocked = false;
        for (int i = 0; i < 5 && !anyBlocked; i++) {
            for (JsonNode b : call(post("/api/recommend/random/banner"), null, null, Map.of("preferences", List.of("noodle", "soup_curry")), 200)) {
                anyBlocked |= blocked.contains(UUID.fromString(b.get("id").asText()));
            }
        }
        assertThat(anyBlocked).isTrue();
        call(post("/api/recommend/random/banner"), null, null,
                Map.of("preferences", List.of("noodle"), "allergies", Map.of("keys", List.of("bad"), "custom", List.of())), 400);
        call(post("/api/recommend/random/banner"), null, null, Map.of("preferences", List.of("unknown")), 400);

        Session s = register();   // DB ไม่แพ้อะไร + body "แพ้ทุกอย่าง" → ไม่สน body
        assertThat(call(post("/api/recommend/random/banner"), s.access(), null, Map.of("allergies", EVERYTHING), 200)).isNotEmpty();
        jdbc.update("UPDATE users SET allergies = '{\"keys\":[\"shrimp\"],\"custom\":[]}'::jsonb WHERE id = ?", s.userId());
        Set<UUID> shrimp = allergies.blockedMenus(s.userId());
        call(post("/api/recommend/random/banner"), s.access(), null, Map.of(), 200)
                .forEach(b -> assertThat(shrimp).doesNotContain(UUID.fromString(b.get("id").asText())));
    }

    // ---------------- แชต AI ----------------

    @Test
    void guestChat_usesAllergiesFromBody_loginUsesDb() throws Exception {
        Map<String, Object> shrimp = Map.of("keys", List.of("shrimp"), "custom", List.of());
        JsonNode g = call(post("/api/recommend/ai/chat"), null, null,
                Map.of("message", "ต้มยำกุ้ง", "mode", "new", "allergies", shrimp), 200);
        assertThat(g.get("reply").asText()).startsWith("เมนูที่ตรงกับที่ขอมีกุ้งซึ่งคุณระบุว่าแพ้");
        Set<UUID> blocked = blocked(shrimp);
        g.get("recipes").forEach(r -> assertThat(blocked).doesNotContain(UUID.fromString(r.get("id").asText())));

        JsonNode bad = call(post("/api/recommend/ai/chat"), null, null,
                Map.of("message", "ต้มยำ", "mode", "new", "allergies", Map.of("keys", List.of("xx"), "custom", List.of())), 400);
        assertThat(bad.get("fieldErrors").has("allergies")).isTrue();

        // login (DB ไม่แพ้อะไร) ส่งอาหารที่แพ้ปลอมมา → ไม่ใช้ → ได้ต้มยำกุ้งตามปกติ
        Session s = register();
        JsonNode u = call(post("/api/recommend/ai/chat"), s.access(), null,
                Map.of("message", "ต้มยำกุ้ง", "mode", "new", "allergies", shrimp), 200);
        assertThat(u.get("reply").asText()).doesNotContain("ซึ่งคุณระบุว่าแพ้");
        assertThat(u.get("recipes")).isNotEmpty();
    }
}
