package com.food.backend.domain.user;

/**
 * users.role (V19, V22). ADMIN เข้า /api/admin/** ได้ทุกอย่าง — ตั้งแอดมินคนแรกด้วย app.admin.grant (AdminBootstrapRunner).
 * REVIEWER เห็นหน้าแอดมินทุกหน้า (GET เท่านั้น — SecurityConfig) แต่แก้อะไรไม่ได้: บัญชีให้ผู้เชี่ยวชาญประเมินระบบ (ReviewerAccountRunner)
 */
public enum Role {
    USER,
    ADMIN,
    REVIEWER
}
