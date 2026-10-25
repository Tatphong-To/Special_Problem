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
 * เปลี่ยน / เพิ่มอีเมล (/api/users/me/email/*) — DB จริง, SMTP เป็น mock (OTP อ่านจากเมลที่ mock ได้รับ).
 * ผู้ใช้ทดสอบขึ้นต้นด้วย "Emch" และถูกลบหลังแต่ละเทสต์.
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
class EmailChangeControllerTest {

    private static final String PW = "Ab1234!56";
    private static final Pattern OTP_IN_MAIL = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JavaMailSender mailSender;

    private final List<String> created = new ArrayList<>();
    private final List<String> emails = new ArrayList<>();

    @AfterEach
    void cleanup() {
        emails.forEach(e -> jdbc.update("DELETE FROM password_reset_otp WHERE email = ?", e));
        TestUsers.delete(jdbc, created);          // + ตัวนับโควตา/OTP ที่ไม่มี FK
        TestUsers.sweep(jdbc, "Emch");             // ของค้างจากรอบที่ถูก kill กลางทาง
    }

    // ---------------- helpers ----------------

    record Session(String username, String email, String access) {
    }

    private Session register() throws Exception {
        String u = "Emch" + ThreadLocalRandom.current().nextInt(100_000, 999_999);
        created.add(u);
        String email = u.toLowerCase() + "@example.com";
        emails.add(email);
        JsonNode res = call(post("/api/auth/register"), null,
                Map.of("username", u, "email", email, "password", PW, "confirmPassword", PW), 201);
        return new Session(u, email, res.get("accessToken").asText());
    }

    private String newEmail(Session s, String tag) {
        String e = (tag + "." + s.username() + "@example.org").toLowerCase();
        emails.add(e);
        return e;
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int status) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        MvcResult r = mvc.perform(req).andReturn();
        String content = r.getResponse().getContentAsString();
        assertThat(r.getResponse().getStatus()).as(content).isEqualTo(status);
        return content.isEmpty() ? null : json.readTree(content);
    }

    private String ticket(Session s) throws Exception {
        return call(post("/api/users/me/email/verify-password"), s.access(), Map.of("currentPassword", PW), 200)
                .get("ticket").asText();
    }

    /** ส่ง OTP แล้วคืนรหัสจากเมลล่าสุด + ตรวจว่าส่งไปที่อีเมลใหม่ */
    private String sendOtp(Session s, String ticket, String to) throws Exception {
        clearInvocations(mailSender);
        call(post("/api/users/me/email/otp"), s.access(), Map.of("ticket", ticket, "newEmail", to), 200);
        return otpSentTo(to);
    }

    private String otpSentTo(String to) {
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(sent.capture());
        SimpleMailMessage msg = sent.getValue();
        assertThat(msg.getTo()).containsExactly(to);
        assertThat(msg.getSubject()).isEqualTo("รหัสยืนยันสำหรับเปลี่ยนอีเมล KinRai");
        Matcher m = OTP_IN_MAIL.matcher(msg.getText());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private String emailOf(String username) {
        return jdbc.queryForObject("SELECT email FROM users WHERE lower(username) = lower(?)", String.class, username);
    }

    private void pastCooldown() {
        emails.forEach(e -> jdbc.update(
                "UPDATE password_reset_otp SET created_at = created_at - interval '2 minutes' WHERE email = ?", e));
    }

    // ---------------- tests ----------------

    @Test
    void allEndpointsRequireLogin() throws Exception {
        call(post("/api/users/me/email/verify-password"), null, Map.of("currentPassword", PW), 401);
        call(post("/api/users/me/email/otp"), null, Map.of("ticket", "x", "newEmail", "a@b.co"), 401);
        call(post("/api/users/me/email/confirm"), null, Map.of("ticket", "x", "otp", "123456"), 401);
    }

    @Test
    void fullFlowChangesEmailNotifiesOldAndCancelsForgotOtp(CapturedOutput output) throws Exception {
        Session s = register();
        // OTP ลืมรหัสผ่านค้างของอีเมลเดิม
        call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 200);
        String t = ticket(s);
        String to = newEmail(s, "New");
        String otp = sendOtp(s, t, to);
        assertThat(emailOf(s.username())).isEqualTo(s.email()); // ยังไม่เปลี่ยนจนกว่าจะ confirm

        clearInvocations(mailSender);
        JsonNode res = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", otp), 200);
        assertThat(res.get("email").asText()).isEqualTo(to);
        assertThat(emailOf(s.username())).isEqualTo(to);
        ArgumentCaptor<SimpleMailMessage> notice = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(notice.capture());
        assertThat(notice.getValue().getTo()).containsExactly(s.email());
        assertThat(notice.getValue().getSubject()).isEqualTo("อีเมลของบัญชี KinRai ถูกเปลี่ยน");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_reset_otp WHERE email = ? AND consumed_at IS NULL",
                Integer.class, s.email())).isZero();

        // ticket / OTP ใช้ซ้ำไม่ได้
        JsonNode err = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", otp), 400);
        assertThat(err.get("error").asText()).isEqualTo("EMAIL_TICKET_INVALID");
        // Forgot Password ด้วยอีเมลใหม่ใช้ได้, อีเมลเดิมไม่พบแล้ว
        call(post("/api/auth/forgot-password"), null, Map.of("email", to), 200);
        call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 404);
        assertThat(output.getAll()).doesNotContain(otp).doesNotContain(t).doesNotContain(PW);
    }

    @Test
    void wrongPasswordThen429() throws Exception {
        Session s = register();
        for (int i = 0; i < 4; i++) {
            JsonNode err = call(post("/api/users/me/email/verify-password"), s.access(), Map.of("currentPassword", "Bad1!2345"), 400);
            assertThat(err.get("fieldErrors").get("currentPassword").asText()).isEqualTo("รหัสผ่านไม่ถูกต้อง");
        }
        // ผิดครั้งที่ 5 = ถูกจำกัดทันที (manual PRO-08) พร้อมเวลาที่ต้องรอ
        JsonNode fifth = call(post("/api/users/me/email/verify-password"), s.access(), Map.of("currentPassword", "Bad1!2345"), 429);
        assertThat(fifth.get("message").asText()).isEqualTo("ลองใหม่อีกครั้งในอีกสักครู่");
        assertThat(fifth.get("retryAfterSeconds").asLong()).isPositive();
        // ระหว่างถูกจำกัด รหัสผ่านถูกก็ยังไม่ได้ ticket
        JsonNode err = call(post("/api/users/me/email/verify-password"), s.access(), Map.of("currentPassword", PW), 429);
        assertThat(err.get("message").asText()).isEqualTo("ลองใหม่อีกครั้งในอีกสักครู่");
    }

    @Test
    void ticketRules() throws Exception {
        Session a = register();
        Session b = register();
        String ta = ticket(a);
        // ไม่มี ticket / ticket ของคนอื่น / หมดอายุ
        call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", "", "newEmail", newEmail(a, "x")), 400);
        JsonNode err = call(post("/api/users/me/email/otp"), b.access(), Map.of("ticket", ta, "newEmail", newEmail(b, "y")), 400);
        assertThat(err.get("error").asText()).isEqualTo("EMAIL_TICKET_INVALID");
        jdbc.update("UPDATE email_change_ticket SET expires_at = now() - interval '1 second' WHERE user_id = "
                + "(SELECT id FROM users WHERE lower(username) = lower(?))", a.username());
        err = call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", ta, "newEmail", newEmail(a, "z")), 400);
        assertThat(err.get("error").asText()).isEqualTo("EMAIL_TICKET_INVALID");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        // ticket ใหม่แทน ticket เก่า
        String t1 = ticket(a);
        String t2 = ticket(a);
        err = call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", t1, "newEmail", newEmail(a, "w")), 400);
        assertThat(err.get("error").asText()).isEqualTo("EMAIL_TICKET_INVALID");
        sendOtp(a, t2, newEmail(a, "v"));
    }

    @Test
    void emailValidation() throws Exception {
        Session a = register();
        Session b = register();
        String t = ticket(a);
        JsonNode err = call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", t, "newEmail", " " + a.email().toUpperCase()), 400);
        assertThat(err.get("fieldErrors").get("newEmail").asText()).isEqualTo("อีเมลนี้เป็นอีเมลปัจจุบันของคุณอยู่แล้ว");
        err = call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", t, "newEmail", b.email().toUpperCase()), 409);
        assertThat(err.get("fieldErrors").get("newEmail").asText()).isEqualTo("อีเมลนี้ถูกใช้แล้ว");
        err = call(post("/api/users/me/email/otp"), a.access(), Map.of("ticket", t, "newEmail", "not-an-email"), 400);
        assertThat(err.get("fieldErrors").has("newEmail")).isTrue();
    }

    @Test
    void takenWhileWaitingIs409AtConfirm() throws Exception {
        Session a = register();
        Session b = register();
        String to = newEmail(a, "race");
        String t = ticket(a);
        String otp = sendOtp(a, t, to);
        jdbc.update("UPDATE users SET email = ? WHERE lower(username) = lower(?)", to, b.username()); // b ชิงไปก่อน
        JsonNode err = call(post("/api/users/me/email/confirm"), a.access(), Map.of("ticket", t, "otp", otp), 409);
        assertThat(err.get("fieldErrors").get("newEmail").asText()).isEqualTo("อีเมลนี้ถูกใช้แล้ว");
        assertThat(emailOf(a.username())).isEqualTo(a.email());
    }

    @Test
    void otpRules() throws Exception {
        Session s = register();
        String t = ticket(s);
        String first = newEmail(s, "first");
        String old = sendOtp(s, t, first);
        pastCooldown();
        String second = newEmail(s, "second"); // เปลี่ยนอีเมลปลายทาง → OTP เก่าใช้ไม่ได้
        String fresh = sendOtp(s, t, second);
        if (!old.equals(fresh)) {
            JsonNode err = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", old), 400);
            assertThat(err.get("error").asText()).isEqualTo("OTP_INVALID");
        }
        String wrong = fresh.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 3; i++) {
            call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", wrong), 400);
        }
        JsonNode err = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", wrong), 400);
        assertThat(err.get("error").asText()).isEqualTo(old.equals(fresh) ? "OTP_TOO_MANY_ATTEMPTS" : "OTP_TOO_MANY_ATTEMPTS");
        err = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", fresh), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_NOT_FOUND");

        // หมดอายุ
        pastCooldown();
        String third = newEmail(s, "third");
        String otp3 = sendOtp(s, t, third);
        jdbc.update("UPDATE password_reset_otp SET expires_at = now() - interval '1 second' WHERE email = ?", third);
        err = call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", otp3), 400);
        assertThat(err.get("error").asText()).isEqualTo("OTP_EXPIRED");
        assertThat(emailOf(s.username())).isEqualTo(s.email());
    }

    @Test
    void cooldownAndQuotaPerUserAndPerTargetSeparateFromForgotPassword() throws Exception {
        Session s = register();
        String t = ticket(s);
        String to = newEmail(s, "q");
        sendOtp(s, t, to);
        JsonNode err = call(post("/api/users/me/email/otp"), s.access(), Map.of("ticket", t, "newEmail", newEmail(s, "q2")), 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_COOLDOWN");
        // โควตาแยก: ลืมรหัสผ่านของอีเมลบัญชียังขอได้ทันที
        call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 200);
        for (int i = 0; i < 4; i++) {
            pastCooldown();
            sendOtp(s, t, to);
        }
        pastCooldown();
        err = call(post("/api/users/me/email/otp"), s.access(), Map.of("ticket", t, "newEmail", newEmail(s, "q3")), 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_HOURLY_LIMIT"); // ครบ 5 ครั้งต่อผู้ใช้
        // กลับกัน: forgot-password ยังไม่ครบโควตาของมันเอง (ขอไปแค่ 1 ครั้ง)
        pastCooldown();
        call(post("/api/auth/forgot-password"), null, Map.of("email", s.email()), 200);

        // ต่ออีเมลปลายทาง: ผู้ใช้อื่นขอส่งไปอีเมลเดียวกันที่ครบ 5 ครั้งแล้ว → 429
        Session other = register();
        String to2 = ticket(other);
        pastCooldown();
        err = call(post("/api/users/me/email/otp"), other.access(), Map.of("ticket", to2, "newEmail", to), 429);
        assertThat(err.get("error").asText()).isEqualTo("OTP_HOURLY_LIMIT");
    }

    @Test
    void accountWithoutEmailCanAddOne() throws Exception {
        Session s = register();
        jdbc.update("UPDATE users SET email = NULL WHERE lower(username) = lower(?)", s.username());
        String t = ticket(s);
        String to = newEmail(s, "add");
        String otp = sendOtp(s, t, to);
        clearInvocations(mailSender);
        call(post("/api/users/me/email/confirm"), s.access(), Map.of("ticket", t, "otp", otp), 200);
        assertThat(emailOf(s.username())).isEqualTo(to);
        verify(mailSender, never()).send(any(SimpleMailMessage.class)); // ไม่มีอีเมลเดิมให้แจ้ง
    }

    @Test
    void smtpDownIs503WithoutCooldown() throws Exception {
        Session s = register();
        String t = ticket(s);
        String to = newEmail(s, "smtp");
        doThrow(new MailSendException("Connection refused")).when(mailSender).send(any(SimpleMailMessage.class));
        JsonNode err = call(post("/api/users/me/email/otp"), s.access(), Map.of("ticket", t, "newEmail", to), 503);
        assertThat(err.get("error").asText()).isEqualTo("MAIL_DELIVERY_FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_reset_otp WHERE email = ?", Integer.class, to)).isZero();
        doNothing().when(mailSender).send(any(SimpleMailMessage.class));
        sendOtp(s, t, to); // ไม่ติด cooldown, ticket ยังใช้ได้
    }
}
