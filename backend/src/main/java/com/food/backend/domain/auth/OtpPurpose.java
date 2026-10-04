package com.food.backend.domain.auth;

import java.util.List;

/**
 * ใช้ OTP ทำอะไร (V12 password_reset_otp.purpose). โควตา/cooldown นับแยกกลุ่ม:
 * กลุ่มรหัสผ่าน ({@link #PASSWORD_GROUP}) นับร่วมกันต่ออีเมล, EMAIL_CHANGE นับแยกต่อผู้ใช้และต่ออีเมลปลายทาง.
 */
public enum OtpPurpose {
    /** ลืมรหัสผ่าน (หน้า Login) */
    PASSWORD_RESET,
    /** เปลี่ยนรหัสผ่านจากหน้าโปรไฟล์ */
    PASSWORD_CHANGE,
    /** ยืนยันอีเมลใหม่ก่อนเปลี่ยนอีเมล (email = อีเมลปลายทาง) */
    EMAIL_CHANGE;

    public static final List<OtpPurpose> PASSWORD_GROUP = List.of(PASSWORD_RESET, PASSWORD_CHANGE);
}
