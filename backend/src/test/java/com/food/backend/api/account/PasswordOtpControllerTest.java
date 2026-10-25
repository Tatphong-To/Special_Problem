package com.food.backend.api.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import com.food.backend.support.TestUsers;

/**
 * เปลี่ยนรหัสผ่านด้วย OTP ทางอีเมลจากหน้าโปรไฟล์ (/api/users/me/password/*) — DB จริง, SMTP เป็น mock.
 * OTP อ่านจากเนื้อหาเมลที่ mock ได้รับ. ผู้ใช้ทดสอบขึ้นต้นด้วย "Potp" และถูกลบหลังแต่ละเทสต์.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE) // ไม่พิมพ์ request body (มีรหัสผ่าน/OTP)
@ExtendWith(OutputCaptureExtension.class)
class PasswordOtpControllerTest {

    private static final String PW = "Ab1234!56";
    private static final String NEW_PW = "Cd6543?21";
    private static final Pattern OTP_IN_MAIL = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JavaMailSender mailSender;

    private final List<String> created = new ArrayList<>();

    @AfterEach
    void cleanup() {
        TestUsers.delete(jdbc, created);          // + ตัวนับโควตา/OTP ที่ไม่มี FK
        TestUsers.sweep(jdbc, "Potp");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    // ---------------- helpers ----------------

    record Session(String username, String email, String access, String refresh) {
    }

    private Session register() throws Exception {
        String u = "Potp" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        String email = u.toLowerCase() + "@example.com";
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", email, "password", PW, "confirmPassword", PW), 201);
        return new Session(u, email, res.get("accessToken").asText(), res.get("refreshToken").asText());
    }

    private Session login(Session s, String password) throws Exception {
        JsonNode res = call(post("/api/auth/login"), null, Map.of("username", s.username(), "password", password), 200);
        return new Session(s.username(), s.email(), res.get("accessToken").asText(), res.get("refreshToken").asText());
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    /** ขอ OTP แล้วคืนรหัสจากเมลล่าสุด + ตรวจว่าส่งไปที่อีเมลของบัญชี */
    private String requestOtp(Session s) throws Exception {
        clearInvocations(mailSender);
        call(post("/api/users/me/password/otp"), s.access(), null, 200);
        return lastOtpSentTo(s.email());
    }

    private String lastOtpSentTo(String email) {
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(sent.capture());
        SimpleMailMessage msg = sent.getValue();
        assertThat(msg.getTo()).containsExactly(email);
        Matcher m = OTP_IN_MAIL.matcher(msg.getText());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private String verifyOtp(Session s, String otp) throws Exception {
        return call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", otp), 200)
                .get("resetToken").asText();
    }

    private Map<String, Object> resetBody(String token, String pw, String confirm, String refresh) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("resetToken", token);
        m.put("newPassword", pw);
        m.put("confirmPassword", confirm);
        m.put("refreshToken", refresh);
        return m;
    }

    /** ย้อนเวลาสร้าง OTP ล่าสุด เพื่อพ้น cooldown 60 วิ โดยไม่ต้องรอจริง */
    private void pastCooldown(String email) {
        jdbc.update("UPDATE password_reset_otp SET created_at = created_at - interval '2 minutes' WHERE email = ?", email);
    }

    // ---------------- tests ----------------

    @Test
    void allEndpointsRequireLogin() throws Exception {
        call(post("/api/users/me/password/otp"), null, null, 401);
        call(post("/api/users/me/password/verify-otp"), null, Map.of("otp", "123456"), 401);
        call(post("/api/users/me/password/reset"), null, resetBody("x", NEW_PW, NEW_PW, null), 401);
    }

    @Test
    void fullFlowKeepsCurrentSessionAndRevokesOthers(CapturedOutput output) throws Exception {
        Session current = register();
        Session other = login(current, PW);

        // แนบอีเมลอื่นมาใน body → ไม่สนใจ ส่งไปที่อีเมลของบัญชีเท่านั้น
        clearInvocations(mailSender);
        JsonNode sent = call(post("/api/users/me/password/otp"), current.access(),
                Map.of("email", "attacker@example.com"), 200);
        assertThat(sent.get("cooldownSeconds").asInt()).isEqualTo(60);
        assertThat(sent.get("expiresInSeconds").asInt()).isPositive();
        String otp = lastOtpSentTo(current.email());
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertThat(mail.getValue().getSubject()).isEqualTo("รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน KinRai");
        assertThat(mail.getValue().getText()).contains("หากท่านไม่ได้เป็นผู้ขอเปลี่ยนรหัสผ่าน");

        String token = verifyOtp(current, otp);
        call(post("/api/users/me/password/reset"), current.access(),
                resetBody(token, NEW_PW, NEW_PW, current.refresh()), 200);

        call(post("/api/auth/refresh"), null, Map.of("refreshToken", other.refresh()), 401);
        call(post("/api/auth/refresh"), null, Map.of("refreshToken", current.refresh()), 200);
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/users/me"),
                current.access(), null, 200);
        call(post("/api/auth/login"), null, Map.of("username", current.username(), "password", PW), 401);
        login(current, NEW_PW);

        // token ใช้ซ้ำไม่ได้
        call(post("/api/users/me/password/reset"), current.access(), resetBody(token, "Ef1234#56", "Ef1234#56", null), 400);
        assertThat(output.getAll()).doesNotContain(otp).doesNotContain(token).doesNotContain(NEW_PW).doesNotContain(PW);
    }

    @Test
    void accountWithoutEmailIs400() throws Exception {
        Session s = register();
        jdbc.update("UPDATE users SET email = NULL WHERE lower(username) = lower(?)", s.username());
        JsonNode err = call(post("/api/users/me/password/otp"), s.access(), null, 400);
        assertThat(err.get("fieldErrors").get("email").asText()).isEqualTo("กรุณาเพิ่มอีเมลในข้อมูลส่วนตัวก่อนเปลี่ยนรหัสผ่าน");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void wrongOtpFiveTimesThenMustRequestNew() throws Exception {
        Session s = register();
        String otp = requestOtp(s);
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 1; i <= 4; i++) {
            JsonNode err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", wrong), 400);
            assertThat(err.get("error").asText()).isEqualTo("OTP_INVALID");
        }
        JsonNode err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", wrong), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_TOO_MANY_ATTEMPTS");
        assertThat(err.get("message").asText()).isEqualTo("ใส่รหัสผิดครบ 5 ครั้ง กรุณาขอรหัสใหม่");   // ครั้งที่ 5 = ครบ (ไม่ใช่ "เกิน")
        err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", otp), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_NOT_FOUND");
    }

    @Test
    void expiredReusedAndOldOtpAreRejected() throws Exception {
        Session s = register();
        String first = requestOtp(s);
        jdbc.update("UPDATE password_reset_otp SET expires_at = now() - interval '1 second' WHERE email = ?", s.email());
        JsonNode err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", first), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_EXPIRED");

        pastCooldown(s.email());
        String old = requestOtp(s);
        pastCooldown(s.email());
        String fresh = requestOtp(s);
        if (!old.equals(fresh)) {
            err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", old), 400);
            assertThat(err.get("error").asText()).isEqualTo("OTP_INVALID"); // ขอใหม่แล้วรหัสเก่าใช้ไม่ได้
        }
        verifyOtp(s, fresh);
        err = call(post("/api/users/me/password/verify-otp"), s.access(), Map.of("otp", fresh), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_NOT_FOUND"); // ใช้ได้ครั้งเดียว
    }

    @Test
    void cooldownAndHourlyQuotaAreSharedWithForgotPassword() throws Exception {
        Session s = register();
        requestOtp(s);
        JsonNode err = call(post("/api/users/me/password/otp"), s.access(), null, 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_COOLDOWN");
        assertThat(err.get("retryAfterSeconds").asInt()).isBetween(1, 60);
        err = call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_COOLDOWN");

        // ครบ 5 ครั้งต่อชั่วโมง (สลับสองทาง) → ครั้งที่ 6 ไม่ว่าทางไหนได้ 429
        for (int i = 0; i < 4; i++) {
            pastCooldown(s.email());
            if (i % 2 == 0) {
                call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 200);
            } else {
                call(post("/api/users/me/password/otp"), s.access(), null, 200);
            }
        }
        pastCooldown(s.email());
        err = call(post("/api/users/me/password/otp"), s.access(), null, 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_HOURLY_LIMIT");
        err = call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_HOURLY_LIMIT");
    }

    @Test
    void resetTokenOfUserACannotChangeUserB() throws Exception {
        Session a = register();
        Session b = register();
        String tokenA = verifyOtp(a, requestOtp(a));
        JsonNode err = call(post("/api/users/me/password/reset"), b.access(), resetBody(tokenA, NEW_PW, NEW_PW, null), 400);
        assertThat(err.get("error").asText()).isEqualTo("RESET_TOKEN_INVALID");
        login(b, PW);
        login(a, PW);
        // token ยังใช้ได้กับเจ้าของ
        call(post("/api/users/me/password/reset"), a.access(), resetBody(tokenA, NEW_PW, NEW_PW, a.refresh()), 200);
    }

    @Test
    void newPasswordRulesAndSameAsOld() throws Exception {
        Session s = register();
        String token = verifyOtp(s, requestOtp(s));
        JsonNode err = call(post("/api/users/me/password/reset"), s.access(), resetBody(token, PW, PW, null), 400);
        assertThat(err.get("fieldErrors").get("newPassword").asText()).isEqualTo("รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
        err = call(post("/api/users/me/password/reset"), s.access(), resetBody(token, "short", "short", null), 400);
        assertThat(err.get("fieldErrors").get("newPassword").asText()).contains("9 ตัว");
        err = call(post("/api/users/me/password/reset"), s.access(), resetBody(token, NEW_PW, "Cd6543?22", null), 400);
        assertThat(err.get("fieldErrors").has("confirmPassword")).isTrue();
        call(post("/api/users/me/password/reset"), s.access(), resetBody(token, NEW_PW, NEW_PW, null), 200);
    }

    @Test
    void smtpDownIs503WithoutCooldown() throws Exception {
        Session s = register();
        doThrow(new MailSendException("Connection refused")).when(mailSender).send(any(SimpleMailMessage.class));
        JsonNode err = call(post("/api/users/me/password/otp"), s.access(), null, 503);
        assertThat(err.get("error").asText()).isEqualTo("MAIL_DELIVERY_FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_reset_otp WHERE email = ?", Integer.class, s.email()))
                .isZero(); // OTP ที่เพิ่งสร้างถูกยกเลิก (rollback)
        doNothing().when(mailSender).send(any(SimpleMailMessage.class));
        requestOtp(s); // ไม่ติด cooldown
    }
}
