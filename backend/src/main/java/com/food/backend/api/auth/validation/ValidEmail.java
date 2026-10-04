package com.food.backend.api.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * อีเมลตาม {@link CredentialRules#emailProblem} — ใช้แทน @Email (ซึ่งยอม "a@b") ให้กฎตรงกับ frontend.
 * ค่าว่างผ่าน (ให้ @NotBlank รายงาน).
 */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidEmailValidator.class)
public @interface ValidEmail {
    String message() default "รูปแบบอีเมลไม่ถูกต้อง";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
