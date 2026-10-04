package com.food.backend.api.preference;

import com.food.backend.domain.preference.FoodPreference;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

/** รายการ key ความชอบ: อย่างน้อย 1, รู้จักทุกตัว, ไม่ซ้ำ ({@link FoodPreference#problem}) */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidFoodPreferences.Validator.class)
public @interface ValidFoodPreferences {
    String message() default "ตัวเลือกความชอบไม่ถูกต้อง";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidFoodPreferences, List<String>> {
        @Override
        public boolean isValid(List<String> value, ConstraintValidatorContext ctx) {
            String problem = FoodPreference.problem(value);
            if (problem == null) {
                return true;
            }
            ctx.disableDefaultConstraintViolation();
            // key จาก client อาจมี { } $ — escape ก่อนใส่ใน message template
            ctx.buildConstraintViolationWithTemplate(problem.replaceAll("([\\\\{}$])", "\\\\$1"))
                    .addConstraintViolation();
            return false;
        }
    }
}
