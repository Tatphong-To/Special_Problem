package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** `app.allergens.*` จาก allergens.yml — ตัวเลือกอาหารที่แพ้ + คำในวัตถุดิบที่ต้องตัด (ดูคำอธิบายในไฟล์ yml) */
@ConfigurationProperties(prefix = "app.allergens")
public record AllergenProperties(int customMaxItems, int customMaxLength, List<Item> items, List<ChatGroup> chatGroups) {

    public AllergenProperties {
        if (customMaxItems <= 0) customMaxItems = 10;
        if (customMaxLength <= 0) customMaxLength = 30;
        items = items == null ? List.of() : List.copyOf(items);
        chatGroups = chatGroups == null ? List.of() : List.copyOf(chatGroups);
    }

    /**
     * @param words      contains (หลังลบวลี except ออกแล้ว)
     * @param exact      ชื่อวัตถุดิบต้องเท่ากันทั้งชื่อ (คำสั้นที่ contains แล้วติดคำอื่น เช่น "นม")
     * @param except     วลีที่ไม่นับ เช่น "น้ำปูนใส" สำหรับปู
     * @param chatWords  คำที่ผู้ใช้พิมพ์หลัง "แพ้" ในแชต AI → key นี้ (เช่น "กุ้ง")
     * @param chatExcept วลีในข้อความแชตที่ไม่นับเพิ่มจาก except (เช่น "ขนม" สำหรับนม)
     */
    public record Item(String key, String label, List<String> words, List<String> exact, List<String> except,
                       List<String> chatWords, List<String> chatExcept) {
        public Item {
            words = words == null ? List.of() : List.copyOf(words);
            exact = exact == null ? List.of() : List.copyOf(exact);
            except = except == null ? List.of() : List.copyOf(except);
            chatWords = chatWords == null ? List.of() : List.copyOf(chatWords);
            chatExcept = chatExcept == null ? List.of() : List.copyOf(chatExcept);
        }
    }

    /** คำรวมในแชต ("อาหารทะเล", "ถั่ว") → ทุก key ในกลุ่ม; notice = ข้อความแจ้งในคำตอบ (ไม่มี = ไม่แจ้ง) */
    public record ChatGroup(List<String> words, List<String> keys, String notice) {
        public ChatGroup {
            words = words == null ? List.of() : List.copyOf(words);
            keys = keys == null ? List.of() : List.copyOf(keys);
        }
    }
}
