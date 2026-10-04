package com.food.backend.exception;

/** ไม่มีเมนูที่สุ่มได้เลย (ข้อมูลว่าง/ถูกกรองหมด) → 503; transaction rollback → โควตาไม่ถูกตัด. */
public class NoRecipeAvailableException extends RuntimeException {
    public NoRecipeAvailableException() {
        super("ยังไม่มีเมนูให้สุ่มในตอนนี้ กรุณาลองใหม่ภายหลัง");
    }
}
