package com.food.backend.api.auth.validation;

import jakarta.validation.ConstraintValidatorContext;

/** ใช้ข้อความเฉพาะกฎที่ผิด (จาก CredentialRules) แทนข้อความ default ของ annotation. */
final class Violations {

    private Violations() {
    }

    /** problem == null = ผ่าน. ข้อความใน CredentialRules ไม่มี { } $ จึงไม่ถูกตีความเป็น template */
    static boolean report(String problem, ConstraintValidatorContext ctx) {
        if (problem == null) {
            return true;
        }
        ctx.disableDefaultConstraintViolation();
        ctx.buildConstraintViolationWithTemplate(problem).addConstraintViolation();
        return false;
    }
}
