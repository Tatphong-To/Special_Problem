package com.food.backend.exception;

/** reset-password: รหัสใหม่ตรงกับรหัสเดิม → 400 ผูกกับช่อง newPassword. */
public class SamePasswordException extends RuntimeException {
    public SamePasswordException() {
        super("รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
    }
}
