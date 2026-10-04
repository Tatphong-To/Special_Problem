package com.food.backend.service.analysis.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.LlmProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ollama `/api/chat` แบบไม่ stream: think=false (กันคำตอบไปอยู่ช่อง thinking), keep_alive ให้โมเดลค้างใน VRAM,
 * format = JSON schema. คำตอบที่ content ว่าง (หรืออยู่ใน thinking แทน) = LlmException ให้ผู้เรียกลองใหม่.
 * log แค่โมเดล + เวลา (ไม่ log prompt/คำตอบ)
 */
public class OllamaLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OllamaLlmClient.class);

    private final LlmProperties props;
    private final ObjectMapper json;
    private final HttpClient http;

    public OllamaLlmClient(LlmProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public String model() {
        return props.model();
    }

    @Override
    public String completeJson(String system, String user, String jsonSchema, Duration timeout) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.model());
        body.put("stream", false);
        body.put("think", false);
        body.put("keep_alive", props.keepAlive());
        body.put("format", readTree(jsonSchema));
        body.put("options", Map.of("temperature", props.temperature(), "num_predict", props.numPredict()));
        body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));

        long started = System.nanoTime();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.baseUrl() + "/api/chat"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long ms = (System.nanoTime() - started) / 1_000_000;
            if (res.statusCode() != 200) {
                log.warn("LLM model={} HTTP {} in {} ms", props.model(), res.statusCode(), ms);
                throw new LlmException("HTTP " + res.statusCode());
            }
            JsonNode msg = json.readTree(res.body()).path("message");
            String content = msg.path("content").asText("");
            if (content.isBlank()) {
                boolean inThinking = !msg.path("thinking").asText("").isBlank();
                log.warn("LLM model={} empty content in {} ms{}", props.model(), ms,
                        inThinking ? " (answer went to thinking field)" : "");
                throw new LlmException(inThinking ? "answer in thinking field" : "empty content");
            }
            log.info("LLM model={} answered in {} ms", props.model(), ms);
            return content;
        } catch (LlmException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("interrupted", e);
        } catch (Exception e) {
            long ms = (System.nanoTime() - started) / 1_000_000;
            log.warn("LLM model={} failed in {} ms: {}", props.model(), ms, e.getClass().getSimpleName());
            throw new LlmException(e.getClass().getSimpleName(), e);
        }
    }

    /** โหลดโมเดลเข้า VRAM ล่วงหน้า (Ollama: generate ที่ไม่มี prompt = load เฉยๆ) */
    @Override
    public void warmUp() {
        long started = System.nanoTime();
        try {
            String body = json.writeValueAsString(Map.of("model", props.model(), "keep_alive", props.keepAlive()));
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.baseUrl() + "/api/generate"))
                    .timeout(Duration.ofMinutes(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            log.info("LLM warm-up model={} HTTP {} in {} ms", props.model(), res.statusCode(),
                    (System.nanoTime() - started) / 1_000_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("LLM warm-up model={} failed: {} (analysis will fall back to templates if it stays down)",
                    props.model(), e.getClass().getSimpleName());
        }
    }

    private JsonNode readTree(String text) {
        try {
            return json.readTree(text);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid JSON schema", e);
        }
    }
}
