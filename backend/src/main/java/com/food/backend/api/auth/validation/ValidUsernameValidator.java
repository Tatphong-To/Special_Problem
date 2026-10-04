package com.food.backend.api.auth.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class ValidUsernameValidator implements ConstraintValidator<ValidUsername, String> {

    private boolean allowEmail;

    @Override
    public void initialize(ValidUsername annotation) {
        allowEmail = annotation.allowEmail();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext ctx) {
        String problem = allowEmail
                ? CredentialRules.loginIdentifierProblem(value)
                : CredentialRules.usernameProblem(value);
        return Violations.report(problem, ctx);
    }
}
