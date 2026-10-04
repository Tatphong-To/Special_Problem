package com.food.backend.api.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * class-level: confirmPassword ต้องตรงกับ password. violation ผูกกับ field "confirmPassword"
 * (ไม่ใช่ระดับ object) → GlobalExceptionHandler ส่งกลับเป็น error รายช่องได้ตรงช่อง.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PasswordsMatchValidator.class)
public @interface PasswordsMatch {
    String message() default "รหัสผ่านไม่ตรงกัน";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
