package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.preference-profile.*` — น้ำหนักของโปรไฟล์ความชอบ (PreferenceProfileService).
 *
 * @param popupWeight      คะแนนตั้งต้นต่อ tag ที่มาจากค่าใน pop-up
 * @param likeWeight       คะแนนต่อ tag ของเมนูที่ถูกใจ (ตอนเพิ่งกดถูกใจ)
 * @param likeHalfLifeDays like ที่เก่าเท่านี้มีน้ำหนักเหลือครึ่งหนึ่ง
 */
@ConfigurationProperties(prefix = "app.preference-profile")
public record PreferenceProfileProperties(
        double popupWeight,
        double likeWeight,
        double likeHalfLifeDays
) {
}
