package com.food.backend.api.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * username ตาม {@link CredentialRules#usernameProblem}. allowEmail = true (ช่อง login) → ค่าที่มี "@"
 * ตรวจเป็นอีเมลแทน ให้บัญชีเก่าที่สมัครด้วยอีเมลล็อกอินได้. ค่าว่างผ่าน (ให้ @NotBlank รายงาน).
 */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidUsernameValidator.class)
public @interface ValidUsername {
    String message() default CredentialRules.USERNAME_RULE;

    boolean allowEmail() default false;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
