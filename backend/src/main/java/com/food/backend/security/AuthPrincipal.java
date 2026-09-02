package com.food.backend.security;

import java.util.UUID;

/**
 * ตัวตนของผู้ใช้ที่ผ่านการ auth แล้ว — เก็บใน SecurityContext เป็น principal.
 * สร้างจาก claim ใน access JWT ล้วน ๆ (ไม่แตะ DB ตอน validate).
 */
public record AuthPrincipal(UUID userId, String email) {
}
