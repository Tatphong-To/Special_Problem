package com.food.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * วิเคราะห์พฤติกรรมการกิน: เปิด properties + thread pool ของงานวิเคราะห์ (async) และการ warm-up LLM.
 * pool เล็ก (LLM ในเครื่องตอบทีละคำขอ) — queue รับงานรอได้
 */
@Configuration
@EnableConfigurationProperties({AnalysisProperties.class, LlmProperties.class, AiRecommendProperties.class,
        AllergenProperties.class})
public class AnalysisConfig {

    @Bean(name = "analysisExecutor")
    public ThreadPoolTaskExecutor analysisExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);
        ex.setMaxPoolSize(2);
        ex.setQueueCapacity(100);
        ex.setThreadNamePrefix("analysis-");
        ex.setWaitForTasksToCompleteOnShutdown(false);
        ex.initialize();
        return ex;
    }
}
