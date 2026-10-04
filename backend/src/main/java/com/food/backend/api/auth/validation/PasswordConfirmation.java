package com.food.backend.api.auth.validation;

/** request ที่มีช่อง "ยืนยันรหัสผ่าน" — ใช้คู่กับ {@link PasswordsMatch}. */
public interface PasswordConfirmation {
    /** รหัสผ่านที่ต้องยืนยัน (password ตอนสมัคร / newPassword ตอนรีเซ็ต) */
    String passwordToConfirm();

    String confirmPassword();
}
