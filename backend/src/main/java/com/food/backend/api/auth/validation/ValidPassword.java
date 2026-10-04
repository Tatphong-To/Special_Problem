package com.food.backend.api.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** รหัสผ่านตาม {@link CredentialRules#passwordProblem} (สมัคร / ตั้งรหัสใหม่ — ไม่ใช้ตอน login). */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPasswordValidator.class)
public @interface ValidPassword {
    String message() default CredentialRules.PASSWORD_RULE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
