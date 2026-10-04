package com.food.backend.api.auth.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialRulesTest {

    // ---- username ----

    @ParameterizedTest
    @ValueSource(strings = {"John01", "abcd", "ABCD", "a1b2c3d4e5f6g7h8i9j0", "1234"})
    void usernameValid(String u) {
        assertThat(CredentialRules.usernameProblem(u)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"john_01", "john 01", "จอห์น", "john-01", "john.01", "jo@n", "ab", "abc",
            "a1b2c3d4e5f6g7h8i9j0x"})
    void usernameInvalid(String u) {
        assertThat(CredentialRules.usernameProblem(u)).isNotNull();
    }

    @Test
    void usernameMessages() {
        assertThat(CredentialRules.usernameProblem("john_01")).isEqualTo(CredentialRules.USERNAME_RULE);
        assertThat(CredentialRules.usernameProblem("ab")).contains("4-20");
    }

    @Test
    void emptyIsLeftToNotBlank() {
        assertThat(CredentialRules.usernameProblem("")).isNull();
        assertThat(CredentialRules.passwordProblem("")).isNull();
        assertThat(CredentialRules.loginIdentifierProblem(null)).isNull();
    }

    // ---- login identifier ----

    @ParameterizedTest
    @ValueSource(strings = {"John01", "old.user@example.com", "a@b.co"})
    void loginIdentifierValid(String id) {
        assertThat(CredentialRules.loginIdentifierProblem(id)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"john_01", "a@b", "a@@b.com", "@b.com", "a b@c.com", "a@b.com."})
    void loginIdentifierInvalid(String id) {
        assertThat(CredentialRules.loginIdentifierProblem(id)).isNotNull();
    }

    // ---- email ----

    @Test
    void emailRules() {
        assertThat(CredentialRules.emailProblem("john@example.com")).isNull();
        assertThat(CredentialRules.emailProblem("a".repeat(242) + "@example.com")).isNull(); // 254 ตัว
        assertThat(CredentialRules.emailProblem("a".repeat(243) + "@example.com")).contains("254");
        assertThat(CredentialRules.emailProblem("john@example")).isEqualTo("รูปแบบอีเมลไม่ถูกต้อง");
        assertThat(CredentialRules.emailProblem("jo hn@example.com")).isNotNull();
    }

    // ---- password ----

    @ParameterizedTest
    @ValueSource(strings = {"Ab1234!56", "123aB$456", "~123456zZ", "aB[123456", "12345z6Q?"})
    void passwordValid(String p) {
        assertThat(CredentialRules.passwordProblem(p)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Ab1234!5",      // 8 ตัว
            "Ab1234!567",    // 10 ตัว
            "ab1234!56",     // ไม่มีพิมพ์ใหญ่ (เล็ก 2)
            "AB1234!56",     // ไม่มีพิมพ์เล็ก (ใหญ่ 2)
            "Ab1234567",     // ไม่มีอักขระพิเศษ
            "Ab12!!3456",    // พิเศษ 2 ตัว (10 ตัว)
            "Ab123!!56",     // พิเศษ 2 ตัว เลข 5
            "Abc123!45",     // เล็ก 2 ตัว
            "Ab1234 56",     // ช่องว่าง
            " Ab1234!5",     // ช่องว่างนำหน้า (ไม่ trim)
            "Ab1234!5ก",     // ภาษาไทย
            "Ab1234\"56",    // " ไม่อยู่ในชุดอักขระพิเศษ
            "Ab1234/56",     // / ไม่อยู่ในชุด
            "Ab1234'56"      // ' ไม่อยู่ในชุด
    })
    void passwordInvalid(String p) {
        assertThat(CredentialRules.passwordProblem(p)).isNotNull();
    }

    @Test
    void everyListedSpecialCharIsAccepted() {
        for (char c : CredentialRules.PASSWORD_SPECIALS.toCharArray()) {
            assertThat(CredentialRules.passwordProblem("Ab" + c + "123456")).as("special %s", c).isNull();
        }
    }

    @Test
    void passwordMessagesNameTheBrokenRule() {
        assertThat(CredentialRules.passwordProblem("Ab1234!5")).contains("9 ตัวพอดี").contains("8");
        assertThat(CredentialRules.passwordProblem("Ab1234 56")).contains("ไม่อนุญาต");
        assertThat(CredentialRules.passwordProblem("Ab123!!56")).contains("อักขระพิเศษ").contains("2");
        assertThat(CredentialRules.passwordProblem("AB1234!56")).contains("ตัวพิมพ์เล็ก");
    }
}
