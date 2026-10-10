package com.food.backend.api.account;

import com.food.backend.api.account.dto.ProfileFields;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.exception.AvatarUploadFailedException;
import com.food.backend.service.account.AvatarStorage;
import com.food.backend.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** /api/users/me (DB จริง; Cloudinary + SMTP เป็น mock). ผู้ใช้ทดสอบขึ้นต้นด้วย "Acct" และถูกลบหลังแต่ละเทสต์ */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE) // ไม่พิมพ์ request body (มีรหัสผ่าน) ลง output ที่ตรวจ
@ExtendWith(OutputCaptureExtension.class)
class AccountControllerTest {

    private static final String PW = "Ab1234!56";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean AvatarStorage avatars;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> created = new ArrayList<>();

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);          // + ตัวนับโควตา/OTP ที่ไม่มี FK
        TestUsers.sweep(jdbc, "Acct");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    // ---------------- helpers ----------------

    record Session(String username, String access, String refresh) {
    }

    private String uniqueName() {
        String u = "Acct" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        return u;
    }

    private Session register(String email) throws Exception {
        String u = uniqueName();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", u);
        body.put("email", email == null ? u.toLowerCase() + "@example.com" : email);
        body.put("password", PW);
        body.put("confirmPassword", PW);
        JsonNode res = call(post("/api/auth/register"), null, body, 201);
        return new Session(u, res.get("accessToken").asText(), res.get("refreshToken").asText());
    }

    private Session login(String username, String password) throws Exception {
        JsonNode res = call(post("/api/auth/login"), null, Map.of("username", username, "password", password), 200);
        return new Session(username, res.get("accessToken").asText(), res.get("refreshToken").asText());
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private static Map<String, Object> profile(String username, Object age, Object gender, Object weight, Object height) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", username);
        m.put("age", age);
        m.put("gender", gender);
        m.put("weightKg", weight);
        m.put("heightCm", height);
        return m;
    }

    private Map<String, Object> userRow(String username) {
        return jdbc.queryForMap("SELECT username, email, age, gender, weight_kg, height_cm, password_hash FROM users"
                + " WHERE lower(username) = lower(?)", username);
    }

    // ---------------- อาหารที่แพ้ ----------------

    private static Map<String, Object> withAllergies(String username, List<String> keys, List<String> custom) {
        Map<String, Object> m = profile(username, null, null, null, null);
        m.put("allergies", Map.of("keys", keys, "custom", custom));
        return m;
    }

    @Test
    void allergiesSaveReadAndKeepWhenOmitted() throws Exception {
        Session s = register(null);
        assertThat(call(get("/api/users/me"), s.access(), null, 200).get("allergies").get("keys").isEmpty()).isTrue();
        JsonNode res = call(patch("/api/users/me"), s.access(),
                withAllergies(s.username(), List.of("shrimp", "milk", "shrimp"), List.of("  ผักชี ", "", "ผักชี")), 200);
        assertThat(res.get("allergies").get("keys")).extracting(JsonNode::asText).containsExactly("shrimp", "milk");
        assertThat(res.get("allergies").get("custom")).extracting(JsonNode::asText).containsExactly("ผักชี");
        assertThat(res.get("allergies").has("empty")).isFalse();
        String stored = jdbc.queryForObject("SELECT allergies::text FROM users WHERE lower(username) = lower(?)", String.class, s.username());
        assertThat(stored).contains("\"keys\"").contains("shrimp").contains("ผักชี");
        // ไม่ส่ง allergies (client เดิม) → ไม่เปลี่ยน
        res = call(patch("/api/users/me"), s.access(), profile(s.username(), 30, null, null, null), 200);
        assertThat(res.get("allergies").get("keys")).hasSize(2);
        // ส่งว่าง → ล้าง
        res = call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of(), List.of()), 200);
        assertThat(res.get("allergies").get("keys").isEmpty() && res.get("allergies").get("custom").isEmpty()).isTrue();
    }

    @Test
    void partialPatch_omittedFieldsKept_explicitNullClears() throws Exception {
        Session s = register(null);
        call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of("egg"), List.of("ผักชี")), 200);
        call(patch("/api/users/me"), s.access(), profile(s.username(), 30, "female", 60.5, 165), 200);

        // ส่งแค่ allergies → ข้อมูลส่วนตัวไม่หาย
        JsonNode res = call(patch("/api/users/me"), s.access(), Map.of("allergies", Map.of("keys", List.of("shrimp"), "custom", List.of())), 200);
        assertThat(res.get("age").asInt()).isEqualTo(30);
        assertThat(res.get("gender").asText()).isEqualTo("female");
        assertThat(res.get("weightKg").decimalValue()).isEqualByComparingTo("60.5");
        assertThat(res.get("heightCm").decimalValue()).isEqualByComparingTo("165");
        assertThat(res.get("username").asText()).isEqualTo(s.username());
        assertThat(res.get("allergies").get("keys")).extracting(JsonNode::asText).containsExactly("shrimp");

        // ส่งแค่ age → ช่องอื่น + allergies ไม่หาย
        res = call(patch("/api/users/me"), s.access(), Map.of("age", 31), 200);
        assertThat(res.get("age").asInt()).isEqualTo(31);
        assertThat(res.get("gender").asText()).isEqualTo("female");
        assertThat(res.get("allergies").get("keys")).hasSize(1);

        // null ชัดเจน = ล้างเฉพาะช่องนั้น
        Map<String, Object> clearWeight = new LinkedHashMap<>();
        clearWeight.put("weightKg", null);
        res = call(patch("/api/users/me"), s.access(), clearWeight, 200);
        assertThat(res.get("weightKg").isNull()).isTrue();
        assertThat(res.get("heightCm").decimalValue()).isEqualByComparingTo("165");
        Map<String, Object> clearAllergies = new LinkedHashMap<>();
        clearAllergies.put("allergies", null);
        res = call(patch("/api/users/me"), s.access(), clearAllergies, 200);
        assertThat(res.get("allergies").get("keys").isEmpty() && res.get("allergies").get("custom").isEmpty()).isTrue();
        assertThat(res.get("age").asInt()).isEqualTo(31);

        // ตรวจเฉพาะช่องที่ส่ง; username ล้างไม่ได้; ชนิดผิด → 400 ช่องนั้น
        JsonNode err = call(patch("/api/users/me"), s.access(), Map.of("age", 0), 400);
        assertThat(err.get("fieldErrors").get("age").asText()).isEqualTo(ProfileFields.AGE_RULE);
        Map<String, Object> noName = new LinkedHashMap<>();
        noName.put("username", null);
        err = call(patch("/api/users/me"), s.access(), noName, 400);
        assertThat(err.get("fieldErrors").get("username").asText()).isEqualTo("กรุณากรอก Username");
        err = call(patch("/api/users/me"), s.access(), Map.of("heightCm", "สูง"), 400);
        assertThat(err.get("fieldErrors").has("heightCm")).isTrue();
        call(patch("/api/users/me"), s.access(), List.of(1, 2), 400);
        assertThat(call(get("/api/users/me"), s.access(), null, 200).get("age").asInt()).isEqualTo(31);   // 400 ไม่เปลี่ยนอะไร
    }

    @Test
    void bmiFromProfile_sameRulesAsAnalysis_atBoundaries() throws Exception {
        Session s = register(null);
        JsonNode me = call(get("/api/users/me"), s.access(), null, 200);
        assertThat(me.get("bmi").isNull()).isTrue();                    // ยังไม่มีน้ำหนัก/ส่วนสูง
        assertThat(me.get("bmiScale")).hasSize(5);
        assertThat(me.get("bmiScale").get(1).get("label").asText()).isEqualTo("ปกติ");
        call(patch("/api/users/me"), s.access(), Map.of("weightKg", 60), 200);
        assertThat(call(get("/api/users/me"), s.access(), null, 200).get("bmi").isNull()).isTrue();   // มีแค่น้ำหนัก

        // ส่วนสูง 200 ซม. (m² = 4) → น้ำหนัก 74 / 92 / 100 / 120 = 18.5 / 23.0 / 25.0 / 30.0 พอดี
        Object[][] cases = {
                {"73.7", "18.4", "น้ำหนักน้อย", "warn"},   // 18.425 → 18.4
                {"73.8", "18.5", "ปกติ", "good"},          // 18.45 ปัด HALF_UP → 18.5 (จัดระดับจากค่าที่ปัดแล้ว)
                {"74", "18.5", "ปกติ", "good"},
                {"91.9", "23.0", "น้ำหนักเกิน", "warn"},   // 22.975 → 23.0
                {"91.7", "22.9", "ปกติ", "good"},
                {"92", "23.0", "น้ำหนักเกิน", "warn"},
                {"99.7", "24.9", "น้ำหนักเกิน", "warn"},
                {"100", "25.0", "อ้วนระดับ 1", "bad"},
                {"119.7", "29.9", "อ้วนระดับ 1", "bad"},
                {"120", "30.0", "อ้วนระดับ 2", "bad"},
        };
        for (Object[] c : cases) {
            JsonNode res = call(patch("/api/users/me"), s.access(), Map.of("weightKg", new java.math.BigDecimal((String) c[0]), "heightCm", 200), 200);
            JsonNode bmi = res.get("bmi");
            assertThat(bmi.get("value").decimalValue()).as("weight " + c[0]).isEqualByComparingTo((String) c[1]);
            assertThat(bmi.get("category").asText()).as("weight " + c[0]).isEqualTo(c[2]);
            assertThat(bmi.get("tone").asText()).as("weight " + c[0]).isEqualTo(c[3]);
        }
        // ล้างส่วนสูง → bmi null
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("heightCm", null);
        assertThat(call(patch("/api/users/me"), s.access(), clear, 200).get("bmi").isNull()).isTrue();
    }

    @Test
    void allergiesValidation() throws Exception {
        Session s = register(null);
        JsonNode err = call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of("lobster"), List.of()), 400);
        assertThat(err.get("fieldErrors").get("allergies").asText()).contains("lobster");
        List<String> eleven = new ArrayList<>();
        for (int i = 0; i < 11; i++) eleven.add("อาหาร" + i);
        err = call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of(), eleven), 400);
        assertThat(err.get("fieldErrors").get("allergies").asText()).contains("10");
        err = call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of(), List.of("ก".repeat(31))), 400);
        assertThat(err.get("fieldErrors").get("allergies").asText()).contains("30");
        call(patch("/api/users/me"), s.access(), withAllergies(s.username(), List.of(), List.of("ก".repeat(30))), 200);
    }

    // ---------------- PATCH /me ----------------

    @Test
    void getAndPatchAllFields() throws Exception {
        Session s = register(null);
        JsonNode me = call(get("/api/users/me"), s.access(), null, 200);
        assertThat(me.get("username").asText()).isEqualTo(s.username());
        assertThat(me.get("age").isNull()).isTrue();

        String renamed = uniqueName();
        JsonNode res = call(patch("/api/users/me"), s.access(), profile("  " + renamed + "  ", 20, "female", 60.5, 165), 200);
        assertThat(res.get("username").asText()).isEqualTo(renamed);
        assertThat(res.get("age").asInt()).isEqualTo(20);
        assertThat(res.get("gender").asText()).isEqualTo("female");
        assertThat(res.get("weightKg").decimalValue()).isEqualByComparingTo("60.5");
        assertThat(res.get("heightCm").decimalValue()).isEqualByComparingTo("165");

        // ล้างค่าที่เว้นว่าง
        res = call(patch("/api/users/me"), s.access(), profile(renamed, null, null, null, null), 200);
        assertThat(res.get("age").isNull()).isTrue();
        assertThat(res.get("gender").isNull()).isTrue();
        assertThat(userRow(renamed).get("weight_kg")).isNull();
    }

    @Test
    void patchOutOfRangeGivesFieldErrors() throws Exception {
        Session s = register(null);
        JsonNode err = call(patch("/api/users/me"), s.access(), profile("a b", 0, "x", 19.9, 250.55), 400);
        JsonNode f = err.get("fieldErrors");
        assertThat(f.get("username").asText()).isNotBlank();
        assertThat(f.get("age").asText()).isEqualTo("อายุต้องเป็นจำนวนเต็ม 1-120");
        assertThat(f.get("gender").asText()).isNotBlank();
        assertThat(f.get("weightKg").asText()).contains("20-300");
        assertThat(f.get("heightCm").asText()).contains("50-250");
        call(patch("/api/users/me"), s.access(), profile(s.username(), 121, null, 300.1, 49), 400);
        call(patch("/api/users/me"), s.access(), profile(s.username(), null, null, 60.25, null), 400); // ทศนิยม 2 ตำแหน่ง
    }

    @Test
    void patchDuplicateUsernameIgnoringCaseIs409() throws Exception {
        Session a = register(null);
        Session b = register(null);
        JsonNode err = call(patch("/api/users/me"), b.access(), profile(a.username().toUpperCase(), null, null, null, null), 409);
        assertThat(err.get("fieldErrors").get("username").asText()).isEqualTo("Username นี้ถูกใช้แล้ว");
        // เปลี่ยนตัวพิมพ์ของชื่อตัวเองได้
        call(patch("/api/users/me"), a.access(), profile(a.username().toUpperCase(), null, null, null, null), 200);
    }

    @Test
    void requiresLogin() throws Exception {
        call(get("/api/users/me"), null, null, 401);
        call(patch("/api/users/me"), null, profile("Someone1", null, null, null, null), 401);
        call(post("/api/users/me/email/verify-password"), null, Map.of("currentPassword", PW), 401);
    }

    @Test
    void patchIgnoresEmail() throws Exception {
        Session s = register(null);
        Map<String, Object> body = profile(s.username(), 25, null, null, null);
        body.put("email", "hijack@example.com");
        JsonNode res = call(patch("/api/users/me"), s.access(), body, 200);
        assertThat(res.get("email").asText()).isEqualTo(s.username().toLowerCase() + "@example.com");
        assertThat(userRow(s.username()).get("email")).isEqualTo(s.username().toLowerCase() + "@example.com");
    }

    // ---------------- avatar ----------------

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final byte[] EXE = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0};

    private MvcResult upload(Session s, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart("/api/users/me/avatar").file(file).header("Authorization", "Bearer " + s.access()))
                .andReturn();
    }

    @Test
    void uploadValidImageStoresUrlAndDeletesOldPublicId() throws Exception {
        Session s = register(null);
        UUID id = UUID.fromString(call(get("/api/users/me"), s.access(), null, 200).get("id").asText());
        jdbc.update("UPDATE users SET avatar_public_id = 'kinrai/avatars/old' WHERE id = ?", id);
        when(avatars.upload(eq(id), any())).thenReturn(
                new AvatarStorage.StoredAvatar("https://res.cloudinary.com/x/image/upload/v1/kinrai/avatars/user_" + id,
                        "kinrai/avatars/user_" + id));

        MvcResult r = upload(s, new MockMultipartFile("file", "me.png", "image/png", PNG));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(r.getResponse().getContentAsString()).get("avatarUrl").asText()).startsWith("https://");
        assertThat(jdbc.queryForObject("SELECT avatar_public_id FROM users WHERE id = ?", String.class, id))
                .isEqualTo("kinrai/avatars/user_" + id);
        verify(avatars).delete("kinrai/avatars/old");

        // login ครั้งถัดไปได้ avatarUrl ใน user info (navbar)
        JsonNode loginRes = call(post("/api/auth/login"), null, Map.of("username", s.username(), "password", PW), 200);
        assertThat(loginRes.get("user").get("avatarUrl").asText()).startsWith("https://");

        r = mvc.perform(delete("/api/users/me/avatar").header("Authorization", "Bearer " + s.access())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT avatar_url FROM users WHERE id = ?", String.class, id)).isNull();
    }

    @Test
    void fakeImageAndOversizeAreRejected() throws Exception {
        Session s = register(null);
        MvcResult r = upload(s, new MockMultipartFile("file", "virus.png", "image/png", EXE));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("JPEG, PNG หรือ WebP");
        r = upload(s, new MockMultipartFile("file", "a.gif", "image/gif", "GIF89a....".getBytes()));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);

        byte[] big = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, big, 0, PNG.length);
        r = upload(s, new MockMultipartFile("file", "big.png", "image/png", big));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("5MB");
        verify(avatars, never()).upload(any(), any());
    }

    @Test
    void cloudinaryErrorOrNotConfiguredIs503() throws Exception {
        Session s = register(null);
        when(avatars.upload(any(), any())).thenThrow(new AvatarUploadFailedException(AvatarUploadFailedException.UPLOAD_FAILED));
        MvcResult r = upload(s, new MockMultipartFile("file", "me.png", "image/png", PNG));
        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat(r.getResponse().getContentAsString()).contains("อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่");

        doThrow(new AvatarUploadFailedException(AvatarUploadFailedException.NOT_CONFIGURED)).when(avatars).upload(any(), any());
        r = upload(s, new MockMultipartFile("file", "me.png", "image/png", PNG));
        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat(r.getResponse().getContentAsString()).contains(AvatarUploadFailedException.NOT_CONFIGURED);
    }
}
