package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.random-pick.*` — การเลือกเมนูตอนกดสุ่ม (RandomMenuPicker).
 *
 * @param exploreRate                 โอกาสสุ่มจากเมนูทั้งหมดโดยไม่สนคะแนน (0..1)
 * @param recentDays                  ตัดเมนูที่ผู้ใช้/guest คนนั้นสุ่มได้ภายในกี่วัน (ตัดแล้วไม่เหลือ → ผ่อนกฎ)
 * @param excludeDessertsUnlessSweet  ไม่ได้เลือก "sweet" → ตัดเมนูที่มี tag กลุ่มของหวาน
 * @param guestHistoryRetentionDays   cleanup ลบ random_spin_history ของ guest ที่เก่ากว่านี้
 */
@ConfigurationProperties(prefix = "app.random-pick")
public record RandomPickProperties(
        double exploreRate,
        int recentDays,
        boolean excludeDessertsUnlessSweet,
        int guestHistoryRetentionDays
) {
}
