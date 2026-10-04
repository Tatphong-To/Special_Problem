package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.account.*` — หน้า "บัญชีของฉัน".
 *
 * @param passwordMaxFailures   ยืนยันรหัสผ่านปัจจุบันผิดได้กี่ครั้ง (เปลี่ยนอีเมล + เปลี่ยนรหัสผ่าน นับรวม) ...
 * @param passwordFailureWindow ... ภายในกี่วินาที — ครบแล้วตอบ 429 จนครั้งแรกพ้นช่วง
 * @param avatarMaxBytes        ขนาดไฟล์รูปโปรไฟล์สูงสุด
 * @param emailChangeTicketTtl  อายุ ticket หลังยืนยันรหัสผ่านตอนเปลี่ยนอีเมล (วินาที)
 */
@ConfigurationProperties(prefix = "app.account")
public record AccountProperties(int passwordMaxFailures, long passwordFailureWindow, long avatarMaxBytes,
                                long emailChangeTicketTtl) {
}
