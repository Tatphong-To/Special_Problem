package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/**
 * `app.random.*` — สุ่มเมนู: โควตาต่อวัน, เขตเวลาที่ใช้ตัดวัน, Anonymous ID cookie, secret.
 *
 * @param zone               วันรีเซ็ตเที่ยงคืนตามเขตเวลานี้ (Asia/Bangkok) ใช้เวลา server เท่านั้น
 * @param userDailyLimit     ครั้ง/วัน/บัญชี
 * @param guestDailyLimit    ครั้ง/วัน/Anonymous ID
 * @param ipDailyLimit       เพดานของ guest ต่อ IP ต่อวัน (กันลบ cookie / incognito วนกด)
 * @param usageRetentionDays ลบแถว random_spin_usage ที่เก่ากว่านี้ (scheduled job)
 * @param bannerSize         จำนวนรูปแบนเนอร์หน้าโหมดสุ่ม
 * @param bannerMinSize      มีเมนูตรงความชอบน้อยกว่านี้ → เติมเมนูอื่นแบบสุ่ม
 * @param anonCookieName     ชื่อ cookie Anonymous ID (kr_anon)
 * @param anonCookieMaxAgeDays อายุ cookie
 * @param anonIdSecret       HMAC key ของ Anonymous ID (${ANON_ID_SECRET})
 * @param ipHashSecret       key ที่ใช้ hash IP (${IP_HASH_SECRET})
 */
@ConfigurationProperties(prefix = "app.random")
public record RandomSpinProperties(
        ZoneId zone,
        int userDailyLimit,
        int guestDailyLimit,
        int ipDailyLimit,
        int usageRetentionDays,
        int bannerSize,
        int bannerMinSize,
        String anonCookieName,
        int anonCookieMaxAgeDays,
        String anonIdSecret,
        String ipHashSecret
) {
}
