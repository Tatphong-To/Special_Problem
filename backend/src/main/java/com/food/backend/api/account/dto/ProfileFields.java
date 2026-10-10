package com.food.backend.api.account.dto;

import com.food.backend.api.auth.validation.ValidUsername;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

/**
 * ข้อมูลส่วนตัวที่แก้ได้ในหน้า "บัญชีของฉัน" (ไม่รวมอีเมล). ส่งครบทุกช่องทุกครั้ง:
 * อายุ/เพศ/น้ำหนัก/ส่วนสูง = null → ล้างค่า. username ถูก trim ก่อน validate.
 * กฎตรงกับ profile.validators.ts ฝั่ง frontend (ข้อความต้องตรงกัน).
 * allergies = null → ไม่เปลี่ยน (client เดิมที่ไม่ส่งช่องนี้); {keys: [], custom: []} → ล้าง.
 * ตรวจ key/จำนวน/ความยาวใน AllergyService.validate (กฎอยู่ใน allergens.yml)
 */
public record ProfileFields(
        @NotBlank(message = "กรุณากรอก Username") @ValidUsername String username,
        @Min(value = 1, message = AGE_RULE) @Max(value = 120, message = AGE_RULE) Integer age,
        @Pattern(regexp = "male|female|other", message = "กรุณาเลือกเพศ ผู้ชาย ผู้หญิง หรืออื่นๆ") String gender,
        @DecimalMin(value = "20.0", message = WEIGHT_RULE) @DecimalMax(value = "300.0", message = WEIGHT_RULE)
        @Digits(integer = 3, fraction = 1, message = WEIGHT_RULE) BigDecimal weightKg,
        @DecimalMin(value = "50.0", message = HEIGHT_RULE) @DecimalMax(value = "250.0", message = HEIGHT_RULE)
        @Digits(integer = 3, fraction = 1, message = HEIGHT_RULE) BigDecimal heightCm,
        AllergiesInput allergies
) {
    public static final String AGE_RULE = "อายุต้องเป็นจำนวนเต็ม 1-120";
    public static final String WEIGHT_RULE = "น้ำหนักต้องอยู่ระหว่าง 20-300 กก. (ทศนิยมได้ 1 ตำแหน่ง)";
    public static final String HEIGHT_RULE = "ส่วนสูงต้องอยู่ระหว่าง 50-250 ซม. (ทศนิยมได้ 1 ตำแหน่ง)";

    public record AllergiesInput(java.util.List<String> keys, java.util.List<String> custom) {
    }

    public ProfileFields {
        username = username == null ? null : username.strip();
        gender = gender == null || gender.isBlank() ? null : gender.strip();
    }
}
