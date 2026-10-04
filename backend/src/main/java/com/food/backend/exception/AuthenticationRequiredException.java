package com.food.backend.exception;

/**
 * 401 จาก endpoint ที่เปิดให้ guest ใช้ได้ แต่ request ส่ง Bearer token ที่หมดอายุ/เสียมา —
 * ถ้าปล่อยเป็น guest ผู้ใช้ที่ login จะถูกนับโควตาผิดคน. ตอบ 401 ให้ frontend interceptor refresh แล้วยิงซ้ำ.
 */
public class AuthenticationRequiredException extends RuntimeException {
    public AuthenticationRequiredException() {
        super("authentication required");
    }
}
