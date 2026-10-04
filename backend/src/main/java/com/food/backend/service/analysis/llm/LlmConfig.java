package com.food.backend.service.analysis.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.LlmProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import java.time.Duration;

/** เลือก LLM จาก app.llm.provider (ollama | none) + warm-up เบื้องหลังตอนแอปพร้อม (ไม่บล็อกการเปิดแอป) */
@Configuration
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    private final LlmProperties props;

    public LlmConfig(LlmProperties props) {
        this.props = props;
    }

    @Bean
    LlmClient llmClient(ObjectMapper json) {
        String provider = props.provider() == null ? "" : props.provider().strip().toLowerCase();
        return switch (provider) {
            case "ollama" -> new OllamaLlmClient(props, json);
            case "none", "" -> new DisabledLlmClient();
            default -> throw new IllegalStateException("app.llm.provider ไม่รู้จัก: " + props.provider());
        };
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUpInBackground(ApplicationReadyEvent event) {
        if (!props.enabled() || !props.warmupOnStartup()) return;
        LlmClient client = event.getApplicationContext().getBean(LlmClient.class);
        Thread t = new Thread(client::warmUp, "llm-warmup");
        t.setDaemon(true);
        t.start();
        log.info("LLM warm-up started in background (model={})", props.model());
    }

    /** provider=none → ไม่มี LLM (ผลวิเคราะห์ใช้ template) */
    static class DisabledLlmClient implements LlmClient {
        @Override
        public String model() {
            return null;
        }

        @Override
        public String completeJson(String system, String user, String jsonSchema, Duration timeout) {
            throw new LlmException("LLM disabled");
        }
    }
}
