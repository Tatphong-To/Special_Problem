package com.food.backend.service.analysis.llm;

import java.time.Duration;

/**
 * LLM ที่ตอบเป็น JSON — เปลี่ยนตัวได้จาก config (app.llm.provider). implementation ต้องไม่ log prompt (มีข้อมูลสุขภาพ)
 */
public interface LlmClient {

    /** ชื่อโมเดลที่ใช้ (บันทึกในผลวิเคราะห์) */
    String model();

    /**
     * ส่ง system + user prompt แล้วคืนข้อความคำตอบ (ควรเป็น JSON ตาม schema).
     *
     * @param jsonSchema JSON schema ของคำตอบ (ใช้บังคับรูปแบบถ้า provider รองรับ)
     * @param timeout    เวลาสูงสุดของคำขอนี้
     * @throws LlmException คำขอล้มเหลว / หมดเวลา / คำตอบว่าง
     */
    String completeJson(String system, String user, String jsonSchema, Duration timeout);

    /** โหลดโมเดลล่วงหน้า (ถ้า provider รองรับ) — ห้าม throw */
    default void warmUp() {
    }

    class LlmException extends RuntimeException {
        public LlmException(String message) {
            super(message);
        }

        public LlmException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
