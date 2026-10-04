package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * `app.llm.*` — LLM ที่เขียนคำแนะนำในผลวิเคราะห์. ค่าเชื่อมต่อมาจาก .env (OLLAMA_BASE_URL, LLM_MODEL, ...).
 *
 * @param provider        ollama | none (none = ใช้ template เสมอ)
 * @param timeout         เวลารวมต่อการขอคำแนะนำ 1 ครั้ง (รวมการลองใหม่)
 * @param keepAlive       ค่า keep_alive ของ Ollama (เช่น 30m) ให้โมเดลค้างใน VRAM
 * @param warmupOnStartup โหลดโมเดลล่วงหน้าตอน backend เริ่ม (เบื้องหลัง)
 */
@ConfigurationProperties(prefix = "app.llm")
public record LlmProperties(
        String provider,
        String baseUrl,
        String model,
        Duration timeout,
        String keepAlive,
        boolean warmupOnStartup,
        double temperature,
        int numPredict
) {
    public boolean enabled() {
        return provider != null && !"none".equalsIgnoreCase(provider.strip());
    }
}
