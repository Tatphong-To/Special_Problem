package com.food.backend.api.auth.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class PasswordsMatchValidator implements ConstraintValidator<PasswordsMatch, PasswordConfirmation> {

    @Override
    public boolean isValid(PasswordConfirmation req, ConstraintValidatorContext ctx) {
        // ช่องว่าง/null ให้ @NotBlank ของแต่ละช่องรายงานเอง ไม่ซ้ำข้อความ
        if (req == null || req.passwordToConfirm() == null || req.confirmPassword() == null
                || req.confirmPassword().isEmpty()) {
            return true;
        }
        // เทียบตรงทุกตัวอักษร (ไม่ trim)
        if (req.passwordToConfirm().equals(req.confirmPassword())) {
            return true;
        }
        ctx.disableDefaultConstraintViolation();
        ctx.buildConstraintViolationWithTemplate(ctx.getDefaultConstraintMessageTemplate())
                .addPropertyNode("confirmPassword")
                .addConstraintViolation();
        return false;
    }
}
