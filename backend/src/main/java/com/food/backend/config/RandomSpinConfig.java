package com.food.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.Random;

/**
 * สุ่มเมนู + โปรไฟล์ความชอบ: เปิด properties, scheduling (ลบ usage/history เก่า), {@link Clock} และ {@link Random} กลาง —
 * service ใช้ bean เหล่านี้แทน now()/new Random() ตรงๆ เพื่อให้เทสต์เลื่อนเวลาและกำหนด seed ได้.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties({RandomSpinProperties.class, PreferenceProfileProperties.class,
        RandomPickProperties.class, RecipeDisplayProperties.class, RecipeQualityProperties.class,
        NonMealProperties.class})
public class RandomSpinConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** ใช้สุ่มเมนู (ไม่ใช่งานด้านความปลอดภัย — token/OTP ใช้ SecureRandom ของตัวเอง) */
    @Bean
    public Random menuRandom() {
        return new Random();
    }
}
