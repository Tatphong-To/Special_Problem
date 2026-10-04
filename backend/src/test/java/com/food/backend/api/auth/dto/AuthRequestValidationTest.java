package com.food.backend.api.auth.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** ตรวจว่า annotation บน DTO ต่อสายถูก: error ลงช่องที่ถูกต้อง, trim username, ไม่ trim password */
class AuthRequestValidationTest {

    private static jakarta.validation.ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static <T> Map<String, Set<String>> errors(T dto) {
        Set<ConstraintViolation<T>> v = validator.validate(dto);
        return v.stream().collect(Collectors.groupingBy(c -> c.getPropertyPath().toString(),
                Collectors.mapping(ConstraintViolation::getMessage, Collectors.toSet())));
    }

    private static final String EMAIL = "john@example.com";

    @Test
    void registerValid() {
        assertThat(errors(new RegisterRequest("John01", EMAIL, "Ab1234!56", "Ab1234!56", true))).isEmpty();
    }

    @Test
    void registerTrimsUsernameAndEmailButNotPassword() {
        RegisterRequest r = new RegisterRequest("  John01  ", "  John@Example.COM ", " Ab1234!5", " Ab1234!5", false);
        assertThat(r.username()).isEqualTo("John01");
        assertThat(r.email()).isEqualTo("john@example.com");
        assertThat(errors(r)).containsOnlyKeys("password");
    }

    @Test
    void registerBlankReportsEveryField() {
        Map<String, Set<String>> e = errors(new RegisterRequest("   ", "  ", "", "", false));
        assertThat(e).containsOnlyKeys("username", "email", "password", "confirmPassword");
        assertThat(e.get("username")).contains("กรุณากรอก Username");
        assertThat(e.get("email")).contains("กรุณากรอกอีเมล");
    }

    @Test
    void registerEmailFormat() {
        assertThat(errors(new RegisterRequest("John01", "john@example", "Ab1234!56", "Ab1234!56", false)))
                .containsOnlyKeys("email");
        String tooLong = "a".repeat(243) + "@example.com"; // 255 ตัว
        assertThat(errors(new RegisterRequest("John01", tooLong, "Ab1234!56", "Ab1234!56", false)))
                .containsOnlyKeys("email");
    }

    @Test
    void registerMismatchIsOnConfirmField() {
        Map<String, Set<String>> e = errors(new RegisterRequest("John01", EMAIL, "Ab1234!56", "Ab1234!57", false));
        assertThat(e).containsOnlyKeys("confirmPassword");
        assertThat(e.get("confirmPassword")).containsExactly("รหัสผ่านไม่ตรงกัน");
    }

    @Test
    void loginDoesNotEnforcePasswordRule() {
        assertThat(errors(new LoginRequest("John01", "oldpass", false))).isEmpty();
        assertThat(errors(new LoginRequest("old.user@example.com", "x", false))).isEmpty();
        assertThat(errors(new LoginRequest("john_01", "x", false))).containsOnlyKeys("username");
        assertThat(errors(new LoginRequest(" ", " ", false))).containsOnlyKeys("username", "password");
    }

    @Test
    void resetPasswordRules() {
        assertThat(errors(new ResetPasswordRequest("tok", "Ab1234!56", "Ab1234!56"))).isEmpty();
        assertThat(errors(new ResetPasswordRequest("tok", "Ab1234!5", "Ab1234!5"))).containsOnlyKeys("newPassword");
        assertThat(errors(new ResetPasswordRequest("tok", "Ab1234!56", "x"))).containsOnlyKeys("confirmPassword");
    }

    @Test
    void verifyOtpNeedsSixDigits() {
        assertThat(errors(new VerifyOtpRequest("a@b.co", "123456"))).isEmpty();
        assertThat(errors(new VerifyOtpRequest("a@b.co", "12345a"))).containsOnlyKeys("otp");
    }

    @Test
    void toStringNeverLeaksSecrets() {
        assertThat(new RegisterRequest("John01", EMAIL, "Ab1234!56", "Ab1234!56", false).toString()).doesNotContain("Ab1234!56");
        assertThat(new LoginRequest("John01", "Ab1234!56", false).toString()).doesNotContain("Ab1234!56");
        assertThat(new ResetPasswordRequest("secret-token", "Ab1234!56", "Ab1234!56").toString())
                .doesNotContain("Ab1234!56").doesNotContain("secret-token");
        assertThat(new VerifyOtpRequest("a@b.co", "123456").toString()).doesNotContain("123456");
    }
}
